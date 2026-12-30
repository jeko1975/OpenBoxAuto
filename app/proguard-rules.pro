# R8 lavora solo sulle librerie. Il codice dell'app resta intero e coi suoi nomi, perche' da fuori lo cercano per nome:
# - app_process, che avvia service.ShellMain dalla shell;
# - libairplay.so, che chiama i metodi di mirror.IAirPlayEvents;
# - la pagina web di mirror.TubePlayer (JavascriptInterface);
# - getResourceAsStream("moduli.txt") e simili, relativi al pacchetto della classe;
# - il registro dei blocchi, che confronta i nomi delle classi fra una versione e l'altra.
-keep class dev.openboxauto.** { *; }

# Nei registri si leggono i nomi degli errori anche quando arrivano dalle librerie.
-keepnames class * extends java.lang.Throwable

-keepattributes SourceFile,LineNumberTable
