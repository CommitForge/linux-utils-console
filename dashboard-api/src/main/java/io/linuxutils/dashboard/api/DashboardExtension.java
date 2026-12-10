package io.linuxutils.dashboard.api;

import java.lang.annotation.*;

/** Stable discovery identity available without constructing a plugin. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface DashboardExtension { String value(); }
