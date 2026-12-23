package com.matoo.user.adapter.out.persistence.user

import org.springframework.aop.SpringProxy
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.core.DecoratingProxy
import org.springframework.data.projection.TargetAware

/** The JDK proxies Spring Data builds for the native-query projections, for a native image. */
class ProjectionRuntimeHints : RuntimeHintsRegistrar {
    override fun registerHints(
        hints: RuntimeHints,
        classLoader: ClassLoader?,
    ) {
        listOf(
            MemberProfileRow::class.java,
            MemberVersion::class.java,
            RestorableRow::class.java,
            UserTotpJpaRepository.SealedRow::class.java,
        ).forEach {
            hints.proxies().registerJdkProxy(it, TargetAware::class.java, SpringProxy::class.java, DecoratingProxy::class.java)
        }
    }
}
