"""Adattatore ELM327 Wi-Fi finto, per provare OpenBoxAuto senza auto (solo libreria standard).

    python tools/elm327_finto.py                 in ascolto su 127.0.0.1:35000 (telefono via USB:
                                                 adb reverse tcp:35000 tcp:35000, indirizzo 127.0.0.1)
    python tools/elm327_finto.py --rete          in ascolto anche per la rete locale
    ... --porta 35001   --senza-auto (quadro spento)   --pezzi (risposte un byte per volta)
    ... --chiudi-dopo 60 (chiude il collegamento dopo tanti secondi, per provare il ricollegamento)

Come molti adattatori veri accetta un collegamento per volta. Risponde come obd/ObdSimulator.kt, con
valori e telaio inventati; ogni comando che non e' una lettura si segnala con «!!».
"""
import argparse, math, socket, time

LETTURE = ("01", "02", "03", "06", "07", "09", "0A")
VIN = "L6T000000S0000001"
PID = (0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x2F, 0x42, 0x46, 0x51)


def valore(pid, t):
    fase = (t % 90) / 90
    kmh = max(0.0, 110 * math.sin(fase * math.pi) - 5)
    giri = 800 + kmh * 25
    due = lambda v: "%04X" % int(v)
    return {0x01: "82076504", 0x04: "40", 0x05: "%02X" % int(min(90, 22 + t * 0.6) + 40), 0x0B: "40",
            0x0C: due(giri * 4), 0x0D: "%02X" % int(kmh), 0x0F: "40", 0x10: due((2.3 + kmh * 0.15) * 100),
            0x11: "30", 0x2F: "9E", 0x42: due(14100), 0x46: "34", 0x51: "01"}.get(pid)


def bitmap(base):
    if base and not any(p > base for p in PID):
        return None
    bit = sum(1 << (32 - (p - base)) for p in PID if base < p <= base + 32)
    return "%08X" % (bit | (1 if any(p > base + 32 for p in PID) else 0))


class Elm:
    def __init__(self, auto):
        self.auto, self.eco, self.spazi, self.testa, self.cercato, self.t0 = auto, True, True, False, False, time.time()

    def fmt(self, h):
        return " ".join(h[i:i + 2] for i in range(0, len(h), 2)) if self.spazi else h

    def can(self, dati):
        """Un messaggio corto, con chi risponde (7E8 e la lunghezza) se le intestazioni sono accese."""
        return "7E8" + ("" if not self.spazi else " ") + self.fmt("%02X" % (len(dati) // 2) + dati) if self.testa else self.fmt(dati)

    def rispondi(self, grezzo):
        c = grezzo.replace(" ", "").upper()
        eco = grezzo + "\r" if self.eco else ""
        if c == "ATZ":
            self.__init__(self.auto)
            return grezzo + "\r\r\rELM327 v1.5"
        if c in ("ATE0", "ATE1"): self.eco = c[-1] == "1"
        if c in ("ATS0", "ATS1"): self.spazi = c[-1] == "1"
        if c in ("ATH0", "ATH1"): self.testa = c[-1] == "1"
        if c == "ATDPN": return eco + "A6"
        if c.startswith("AT"): return eco + "OK"
        if not self.auto:
            time.sleep(1.5)
            return eco + "SEARCHING...\rUNABLE TO CONNECT"
        prima, self.cercato = ("" if self.cercato else "SEARCHING...\r"), True
        if c.startswith("01") and len(c) == 4:
            pid = int(c[2:], 16)
            v = bitmap(pid) if pid % 0x20 == 0 else valore(pid, time.time() - self.t0)
            return eco + prima + (self.can("41%02X" % pid + v) if v else "NO DATA")
        if c == "03": return eco + self.can("430201330420")
        if c in ("07", "0A"): return eco + self.can("4700" if c == "07" else "4A00")
        if c == "0902":
            h = VIN.encode().hex().upper()
            return eco + "\r".join(["014", "0:" + self.fmt("490201" + h[:6]), "1:" + self.fmt(h[6:20]), "2:" + self.fmt(h[20:])])
        return eco + "NO DATA"


def servi(s, a):
    elm, riga, fine = Elm(not a.senza_auto), b"", time.time() + (a.chiudi_dopo or 1e9)
    s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    s.settimeout(1)
    n = 0
    while time.time() < fine:
        try:
            b = s.recv(1)
        except socket.timeout:
            continue
        if not b:
            break
        if b != b"\r":
            riga += b
            continue
        cmd, riga = riga.decode("ascii", "replace"), b""
        n += 1
        c = cmd.replace(" ", "").upper()
        vietato = not c.startswith("AT") and c[:2] not in LETTURE
        if n <= 25 or vietato:
            print("!!" if vietato else "  ", cmd, flush=True)
        time.sleep(0.02)
        r = (elm.rispondi(cmd) + "\r\r>").encode()
        if a.pezzi:
            for i in range(len(r)):
                s.sendall(r[i:i + 1])
        else:
            s.sendall(r)
    return n


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--rete", action="store_true")
    p.add_argument("--porta", type=int, default=35000)
    p.add_argument("--senza-auto", action="store_true")
    p.add_argument("--pezzi", action="store_true")
    p.add_argument("--chiudi-dopo", type=float)
    a = p.parse_args()
    srv = socket.socket()
    srv.bind(("0.0.0.0" if a.rete else "127.0.0.1", a.porta))
    srv.listen(1)
    print("ELM327 finto in ascolto sulla porta", a.porta, flush=True)
    while True:
        s, chi = srv.accept()
        print(time.strftime("%H:%M:%S"), "collegato", "dal PC" if chi[0].startswith("127.") else "dalla rete", flush=True)
        try:
            n = servi(s, a)
        except OSError as e:
            n = type(e).__name__
        s.close()
        print(time.strftime("%H:%M:%S"), "scollegato, comandi:", n, flush=True)


if __name__ == "__main__":
    main()
