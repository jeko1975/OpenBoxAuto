# libairplay.so

Il ricevitore AirPlay di OpenBoxAuto: lo schermo di un iPhone o iPad («Duplica schermo») nella schermata «Altro telefono».
Tutto finisce dentro l'APK, non serve installare altro. Gira in un processo suo (`mirror/AirPlayService.kt`), solo mentre
quella schermata è aperta.

*AirPlay receiver (screen mirroring only) built into the APK. Third-party code and local changes are listed below.*

| Cartella | Da dove viene | Licenza |
| --- | --- | --- |
| `uxplay/` | `lib/` di [UxPlay](https://github.com/FDH2/UxPlay) 1.73.7, commit `df67c21` | GPL-3.0 (`uxplay/LICENSE`) |
| `uxplay/playfair/` | dentro UxPlay | GPL-3.0 (`LICENSE.md`) |
| `uxplay/llhttp/` | [llhttp](https://github.com/nodejs/llhttp), dentro UxPlay | MIT (`LICENSE-MIT`) |
| `libplist/` | [libplist](https://github.com/libimobiledevice/libplist), commit `f41b1ea`, solo i file C | LGPL-2.1 o successive (`COPYING.LESSER`) |
| `openssl/` | [OpenSSL](https://www.openssl.org) 3.5.10: qui solo header generati ed elenco dei file; il sorgente lo scarica CMake controllando lo SHA-256 | Apache-2.0 (`openssl/LICENSE.txt`) |
| `airplay_dnssd.c` | `android_dnssd_shim.c` di [android-airplay-server](https://github.com/jqssun/android-airplay-server) | GPL-3.0 |
| `airplay_jni.c` | nostro, sul modello di quello dello stesso progetto | GPL-3.0 |

## Modifiche a UxPlay

Segnate nel codice con «OpenBoxAuto».

- Tolti i video passati per indirizzo (HLS): `airplay_video.c`, `http_handlers.h`, `fcup_request.h` e il ramo HTTP di `raop.c`.
  Resta la duplicazione dello schermo.
- **Abbinamento.** Il terzo passo di `/pair-setup-pin` vuole che il secondo sia riuscito: prima, saltandolo, la chiave di
  sessione era tutta zeri e ci si abbinava senza conoscere il codice. `SETUP` è rifiutato a chi non ha scritto il codice e non
  è già abbinato, qualunque strada abbia preso. Cinque codici sbagliati e non se ne accettano altri finché non si riapre.
- Risponde solo a indirizzi della rete locale.
- Misure controllate dove le decide chi trasmette: chiavi, `eiv`/`ekey`, pacchetti video, SPS e PPS. Niente `assert` su
  un'intestazione diversa, niente codice nel registro.
- Tre correzioni di android-airplay-server: volume con l'audio in pausa, sessione che resta alla richiesta Bluetooth,
  lunghezza della prova del codice.

## Aggiornare OpenSSL

Gli header di `openssl/gen` escono da `Configure linux-generic64` con le opzioni qui sotto e `make build_generated`;
`include/openssl/configuration.h` e `include/crypto/bn_conf.h` sono poi resi validi per 32 e 64 bit con `__LP64__`.
`openssl/sources.txt` è l'elenco dei file che il collegatore usa davvero (dal file `-Wl,-Map`), più quello per i 32 bit.

```
no-asm no-shared no-apps no-tests no-docs no-module no-dso no-engine no-legacy no-sock no-ssl no-tls no-dtls 
no-quic no-http no-ocsp no-cmp no-cms no-ct no-ts no-srp no-srtp no-psk no-comp no-ui-console 
no-autoload-config no-autoerrinit no-err no-filenames no-deprecated no-gost no-idea no-camellia no-aria 
no-seed no-sm2 no-sm3 no-sm4 no-bf no-cast no-des no-rc2 no-rc4 no-rc5 no-md2 no-md4 no-mdc2 no-rmd160 
no-whirlpool no-blake2 no-siphash no-siv no-ocb no-chacha no-poly1305 no-scrypt no-argon2 no-dsa no-dh 
no-ec2m no-ml-dsa no-ml-kem no-slh-dsa no-cached-fetch no-secure-memory no-fips no-uplink no-async 
no-multiblock no-rdrand no-nextprotoneg
```
