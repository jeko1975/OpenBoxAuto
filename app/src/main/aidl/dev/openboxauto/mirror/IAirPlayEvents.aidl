package dev.openboxauto.mirror;

oneway interface IAirPlayEvents {
    void ready();
    /** Codice da mostrare; vuoto: troppi sbagliati, non se ne accettano altri. */
    void code(String code);
    /** Un iPhone trasmette. */
    void showing(String name);
    void size(int width, int height);
    void finished();
    /** Per il registro dell'app, che sta nell'altro processo. */
    void log(String line);
}
