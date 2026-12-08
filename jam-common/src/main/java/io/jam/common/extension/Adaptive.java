package io.jam.common.extension;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares that a method (or a whole implementation) resolves its target extension at runtime
 * from a {@link io.jam.common.url.JamURL} parameter.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Adaptive {

    /**
     * URL parameter keys used to locate the extension name. When empty, the interface simple name
     * in lower case is used.
     */
    String[] value() default {};
}
