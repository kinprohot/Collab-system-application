package com.collab.client.net.udp;

import java.io.Closeable;

/**
 * Abstraction over microphone audio frame capture for hardware decoupling in tests.
 */
public interface AudioCaptureSource extends Closeable {
    void open() throws Exception;

    int readFrame(byte[] buffer);

    @Override
    void close();
}
