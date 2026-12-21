# Bug risolti

## 2026-12-21 — Schermo dell'auto fermo sulla pagina di prova (commit b1d6a81)
- **Sintomo**: dopo l'installazione o l'avvio, lo schermo dell'auto restava sulla pagina di
  prova ("servizio in avvio", 0 fps) anche dopo che il servizio Shizuku era pronto, e i tocchi
  non cambiavano l'immagine.
- **Causa**: se il servizio Shizuku si collegava dopo l'arrivo della superficie di Android
  Auto, si mostrava prima la pagina di prova su un display virtuale agganciato alla superficie.
  Al passaggio al compositore quel display si staccava in ritardo, e `eglCreateWindowSurface`
  falliva con `EGL_BAD_ALLOC` ("already connected to another API").
- **Correzione**: la pagina di prova stacca la superficie (`surface = null`) prima di
  rilasciare il display; `Compositor.attach` riprova l'aggancio fino a 20 volte ogni 50 ms e,
  se non ci riesce, segnala l'errore invece di restare fermo.
