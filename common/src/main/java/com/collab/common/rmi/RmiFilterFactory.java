package com.collab.common.rmi;

import java.io.ObjectInputFilter;

/**
 * Configures strict deserialization allowlist filters for the Java RMI quiz service (JDK 17+).
 */
public final class RmiFilterFactory {

    private static final String BASE_QUIZ_FILTER_PATTERN =
            "maxdepth=10;maxrefs=2000;maxbytes=262144;maxarray=500;"
                    + "com.collab.common.dto.quiz.*;"
                    + "com.collab.common.rmi.QuizRemoteService;"
                    + "java.lang.Object;java.lang.Record;java.lang.String;java.lang.Number;java.lang.Integer;java.lang.Long;"
                    + "java.lang.Boolean;java.lang.Double;java.lang.Enum;"
                    + "java.lang.Throwable;java.lang.Exception;java.lang.StackTraceElement;"
                    + "java.io.IOException;"
                    + "java.lang.reflect.Proxy;"
                    + "java.util.List;java.util.ArrayList;"
                    + "java.util.Collections$UnmodifiableCollection;"
                    + "java.util.Collections$UnmodifiableList;"
                    + "java.util.Collections$UnmodifiableRandomAccessList;"
                    + "java.util.Collections$EmptyList;"
                    + "java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN;"
                    + "java.time.Instant;java.time.Ser;"
                    + "java.rmi.Remote;java.rmi.RemoteException;java.rmi.ServerException;"
                    + "java.rmi.server.RemoteObject;java.rmi.server.RemoteStub;"
                    + "java.rmi.server.RemoteObjectInvocationHandler;"
                    + "java.rmi.server.ObjID;java.rmi.server.UID;"
                    + "sun.rmi.server.UnicastRef;sun.rmi.transport.LiveRef;"
                    + "sun.rmi.transport.tcp.TCPEndpoint;";

    private static final String QUIZ_FILTER_PATTERN = BASE_QUIZ_FILTER_PATTERN + "!*";

    private static final String REGISTRY_FILTER_PATTERN = BASE_QUIZ_FILTER_PATTERN + "jdk.proxy*.*;!*";

    private RmiFilterFactory() {
    }

    public static ObjectInputFilter createStrictQuizFilter() {
        ObjectInputFilter baseFilter = ObjectInputFilter.Config.createFilter(QUIZ_FILTER_PATTERN);
        return info -> {
            Class<?> cl = info.serialClass();
            if (cl != null && java.lang.reflect.Proxy.isProxyClass(cl)) {
                if (info.depth() > 10 || info.references() > 2000 || info.streamBytes() > 262_144) {
                    return ObjectInputFilter.Status.REJECTED;
                }
                for (Class<?> iface : cl.getInterfaces()) {
                    if (iface != QuizRemoteService.class && iface != java.rmi.Remote.class) {
                        return ObjectInputFilter.Status.REJECTED;
                    }
                }
                return ObjectInputFilter.Status.ALLOWED;
            }
            return baseFilter.checkInput(info);
        };
    }

    public static void installJvmGlobalQuizFilters() {
        System.setProperty("sun.rmi.registry.registryFilter", REGISTRY_FILTER_PATTERN);
        System.setProperty("sun.rmi.transport.dgcFilter", REGISTRY_FILTER_PATTERN);
        if (ObjectInputFilter.Config.getSerialFilter() == null) {
            ObjectInputFilter.Config.setSerialFilter(createStrictQuizFilter());
        }
    }
}
