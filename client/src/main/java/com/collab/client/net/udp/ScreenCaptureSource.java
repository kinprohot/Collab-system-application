package com.collab.client.net.udp;

import java.io.IOException;

/**
 * Abstraction over desktop screen capture returning JPEG-encoded frame bytes.
 */
@FunctionalInterface
public interface ScreenCaptureSource {
    byte[] captureJpeg(float quality) throws IOException;
}
