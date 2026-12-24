package dev.openboxauto.mirror;

import android.view.Surface;
import dev.openboxauto.mirror.IAirPlayEvents;

/** Il ricevitore AirPlay, in un processo suo (AirPlayService). */
interface IAirPlay {
    oneway void start(IAirPlayEvents events, String name);
    /** Aspetta che la superficie di prima sia libera: poi la puo' usare un altro. */
    void setSurface(in Surface surface);
    /** Solo se a riceverlo e' ancora lo stesso [events]. */
    oneway void stop(IAirPlayEvents events);
}
