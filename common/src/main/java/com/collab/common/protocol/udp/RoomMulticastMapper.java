package com.collab.common.protocol.udp;

/**
 * Deterministically maps room IDs to Class D multicast addresses (230.0.x.y) and distinct UDP ports.
 */
public final class RoomMulticastMapper {

    private static final int BASE_PORT = 5500;
    private static final int PORT_SPAN = 1000;

    private RoomMulticastMapper() {
    }

    public static String multicastIpForRoom(long roomId) {
        if (roomId <= 0) {
            throw new IllegalArgumentException("roomId must be positive");
        }
        long index = roomId - 1;
        int host = (int) (index % 254) + 1;   // 1..254, avoids .0 and .255
        int block = (int) ((index / 254) % 250);
        return "230.0." + block + "." + host;
    }

    public static int multicastPortForRoom(long roomId) {
        if (roomId <= 0) {
            throw new IllegalArgumentException("roomId must be positive");
        }
        return BASE_PORT + (int) (roomId % PORT_SPAN);
    }
}
