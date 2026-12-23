package com.matoo.core.testsupport

import com.matoo.core.support.env.AppEnvironment
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.env.MapPropertySource
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.aot.DisabledInAotMode
import java.sql.DriverManager
import java.util.UUID

/**
 * The whole service on PostgreSQL with its Flyway migrations, for what H2 cannot show: triggers,
 * row locks, partial indexes and native SQL. Skipped unless TEST_DATABASE_URL
 * (`postgres://user:password@host:port/db`) is set, as the CI workflow does.
 * Left out of ahead-of-time processing, which starts the context of every test class, also without the variable.
 */
@Target(AnnotationTarget.CLASS)
@SpringBootTest
@ActiveProfiles("test")
@DisabledInAotMode
@EnabledIfEnvironmentVariable(named = PostgresTestSchema.URL, matches = ".+")
@ContextConfiguration(initializers = [PostgresTestSchema::class])
annotation class PostgresTest

/** Gives each context a schema of its own, dropped when the JVM ends: the services' Flyway versions overlap. */
class PostgresTestSchema : ApplicationContextInitializer<ConfigurableApplicationContext> {
    override fun initialize(context: ConfigurableApplicationContext) {
        val url = checkNotNull(System.getenv(URL)) { "$URL is not set" }
        val schema = "test_" + UUID.randomUUID().toString().replace("-", "")
        val datasource = AppEnvironment.datasource(url + (if ('?' in url) "&" else "?") + "currentSchema=$schema")
        val properties =
            datasource +
                mapOf(
                    "spring.datasource.driver-class-name" to "org.postgresql.Driver",
                    "spring.flyway.enabled" to "true",
                    "spring.jpa.hibernate.ddl-auto" to "none",
                    "spring.jpa.properties.hibernate.dialect" to "org.hibernate.dialect.PostgreSQLDialect",
                )
        context.environment.propertySources.addFirst(MapPropertySource("postgresTest", properties))
        Runtime.getRuntime().addShutdownHook(Thread { drop(schema, datasource) })
    }

    private fun drop(
        schema: String,
        datasource: Map<String, String>,
    ) {
        val (url, user, password) = listOf("url", "username", "password").map { datasource.getValue("spring.datasource.$it") }
        DriverManager.getConnection(url, user, password).use { connection ->
            connection.createStatement().use {
                it.execute("set lock_timeout = '10s'")
                it.execute("drop schema if exists $schema cascade")
            }
        }
    }

    companion object {
        const val URL = "TEST_DATABASE_URL"
    }
}
