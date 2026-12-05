package dev.drivebridge.app.calls;

/** Runs as the shell user through Shizuku: chooses which microphone calls use. */
interface IMicRoute {
    void destroy() = 16777114; // Shizuku's own code for ending the service

    /** Calls take the phone's built-in microphone at [address]; "ok …" or "error …". */
    String usePhoneMic(String address) = 1;

    /** Back to Android's own choice (the car's microphone while the car is connected). */
    String clear() = 2;

    /** Records the caller's voice (VOICE_DOWNLINK) as 16 kHz mono 16-bit into [sink] until stopDownlink; "ok …" or "error …". */
    String startDownlink(in ParcelFileDescriptor sink) = 3;

    void stopDownlink() = 4;
}
