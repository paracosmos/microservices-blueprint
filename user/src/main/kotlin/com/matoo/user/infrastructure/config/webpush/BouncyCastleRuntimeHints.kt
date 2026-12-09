package com.matoo.user.infrastructure.config.webpush

import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.aot.hint.TypeReference
import java.io.File
import java.util.jar.JarFile

/** Registers the BouncyCastle provider's reflectively loaded classes so web push works in a native image. */
class BouncyCastleRuntimeHints : RuntimeHintsRegistrar {
    override fun registerHints(
        hints: RuntimeHints,
        classLoader: ClassLoader?,
    ) {
        val jar =
            File(
                BouncyCastleProvider::class.java.protectionDomain.codeSource.location
                    .toURI(),
            )
        val mappings =
            JarFile(jar).use { file ->
                file
                    .entries()
                    .asSequence()
                    .map { it.name }
                    .filter { it.startsWith("org/bouncycastle/jcajce/provider/") && it.endsWith("\$Mappings.class") }
                    .map { it.removeSuffix(".class").replace('/', '.') }
                    .toList()
            }
        val services = BouncyCastleProvider().services.map { it.className }
        (mappings + services).distinct().forEach {
            hints.reflection().registerType(TypeReference.of(it), MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
        }
    }
}
