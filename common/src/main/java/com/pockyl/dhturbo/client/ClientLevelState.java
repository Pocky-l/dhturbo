package com.pockyl.dhturbo.client;

/** Added to Distant Horizons' {@code DhClientLevel} by {@code DhClientLevelMixin}. */
public interface ClientLevelState {
    /** Whether the server runs Distant Horizons and sends LODs itself. */
    boolean dhturbo$serverSendsLods();

    /** Whether DH Turbo generates this level on the client right now. */
    boolean dhturbo$generatesHere();
}
