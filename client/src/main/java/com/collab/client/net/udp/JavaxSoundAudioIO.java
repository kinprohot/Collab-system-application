package com.collab.client.net.udp;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * Standard {@code javax.sound.sampled} 16 kHz / 16-bit / mono / 20 ms (640B) PCM capture & playback.
 */
public final class JavaxSoundAudioIO {

    public static final AudioFormat FORMAT = new AudioFormat(16_000f, 16, 1, true, false);
    public static final int FRAME_BYTES = 640; // 20 ms of 16kHz 16-bit mono PCM

    private JavaxSoundAudioIO() {
    }

    public static final class MicCaptureSource implements AudioCaptureSource {
        private volatile TargetDataLine line;

        @Override
        public void open() throws LineUnavailableException {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, FORMAT);
            TargetDataLine target = (TargetDataLine) AudioSystem.getLine(info);
            target.open(FORMAT, FRAME_BYTES * 8);
            target.start();
            this.line = target;
        }

        @Override
        public int readFrame(byte[] buffer) {
            TargetDataLine l = line;
            if (l == null || !l.isOpen()) {
                return -1;
            }
            return l.read(buffer, 0, Math.min(buffer.length, FRAME_BYTES));
        }

        @Override
        public void close() {
            TargetDataLine l = line;
            if (l != null) {
                l.stop();
                l.close();
            }
        }
    }

    public static final class SpeakerPlaybackSink implements AudioPlaybackSink {
        private volatile SourceDataLine line;

        @Override
        public void open() throws LineUnavailableException {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
            SourceDataLine source = (SourceDataLine) AudioSystem.getLine(info);
            source.open(FORMAT, FRAME_BYTES * 8);
            source.start();
            this.line = source;
        }

        @Override
        public void writeFrame(byte[] pcmData) {
            SourceDataLine l = line;
            if (l != null && l.isOpen() && pcmData != null && pcmData.length > 0) {
                l.write(pcmData, 0, pcmData.length);
            }
        }

        @Override
        public void close() {
            SourceDataLine l = line;
            if (l != null) {
                l.stop();
                l.drain();
                l.close();
            }
        }
    }
}
