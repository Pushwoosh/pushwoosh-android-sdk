package com.pushwoosh.inapp.view;

import androidx.annotation.NonNull;

import com.pushwoosh.exception.PushwooshException;
import com.pushwoosh.inapp.event.RichMediaErrorEvent;
import com.pushwoosh.inapp.network.model.Resource;
import com.pushwoosh.internal.event.EventBus;

final class RichMediaDisplayFailure {
    private RichMediaDisplayFailure() {}

    static void report(@NonNull Resource resource, @NonNull Throwable cause) {
        EventBus.sendEvent(new RichMediaErrorEvent(
                resource, new PushwooshException("Failed to build Rich Media view: " + resource.getCode(), cause)));
    }
}
