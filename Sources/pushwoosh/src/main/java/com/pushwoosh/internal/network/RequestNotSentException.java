package com.pushwoosh.internal.network;

/**
 * A send that failed before anything reached the network, for a reason other than a local gate: the request
 * cannot be expressed on the wire protocol or the connection to use could not be created.
 * <p>
 * Thrown by a {@link ProtocolAdapter}; the operation record then names no actual protocol. Terminal by design:
 * it is not a {@link ConnectionException}, so no retry owner repeats the send.
 */
public class RequestNotSentException extends NetworkException {
    public RequestNotSentException(String description) {
        super(description);
    }
}
