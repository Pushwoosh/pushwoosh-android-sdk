package com.pushwoosh.internal;

/**
 * Marks a screen that belongs to the SDK. Marked screens do not send {@code PW_ScreenOpen} and never
 * become the reported screen name; subclasses inherit the mark.
 * <p>
 * Rule for SDK authors: every activity and every androidx fragment shipped by the SDK must implement
 * this interface, directly or through a marked base class. An unmarked SDK screen is reported as a
 * screen of the host app. Screens are recognised by this mark and not by class name, because R8
 * renames SDK classes in a minified app.
 */
public interface SdkScreen {}
