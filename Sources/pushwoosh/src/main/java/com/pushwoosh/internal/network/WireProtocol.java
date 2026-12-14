package com.pushwoosh.internal.network;

/**
 * Wire protocol a request is sent over. {@link #HTTP} is the default; {@link #GRPC} is experimental and
 * applies only to the {@link ProtocolRouting#isGrpcExperimentMethod experiment methods}.
 */
public enum WireProtocol {
    HTTP,
    GRPC
}
