package com.collab.client.net.udp;

import java.io.Closeable;

/**
 * Abstraction over speaker audio playback for hardware decoupling in tests.
 */
public interface AudioPlaybackSink extends Closeable {
    void open() throws Exception;

    void writeFrame(byte[] pcmData);

    @Override
    void close();
}
