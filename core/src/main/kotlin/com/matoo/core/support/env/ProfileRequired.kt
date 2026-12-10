package com.matoo.core.support.env

import org.springframework.boot.context.event.ApplicationPreparedEvent
import org.springframework.context.ApplicationListener

/**
 * Stops a start with no active profile, as the Rust services do without `APP_PROFILE`. Checked
 * once the context is prepared, after tests have applied their profile. The AOT build runs with
 * none and is let through.
 */
class ProfileRequired : ApplicationListener<ApplicationPreparedEvent> {
    override fun onApplicationEvent(event: ApplicationPreparedEvent) {
        if (System.getProperty("spring.aot.processing") == "true") return
        check(
            event.applicationContext.environment.activeProfiles
                .isNotEmpty(),
        ) {
            "${AppEnvironment.PROFILE} is not set; use one of: local, k8s, fly"
        }
    }
}
