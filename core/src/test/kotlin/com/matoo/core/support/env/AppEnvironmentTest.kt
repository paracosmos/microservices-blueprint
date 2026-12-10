package com.matoo.core.support.env

import org.springframework.boot.SpringApplication
import org.springframework.core.env.AbstractEnvironment
import org.springframework.core.env.MapPropertySource
import kotlin.test.Test
import kotlin.test.assertEquals

class AppEnvironmentTest {
    @Test
    fun `a postgres URL becomes the datasource and its currentSchema the schema`() {
        val props =
            AppEnvironment.datasource(
                "postgres://postgres.abc:p%40ss@pooler.example.com:6543/postgres?sslmode=require&currentSchema=matoo_user",
            )

        assertEquals(
            "jdbc:postgresql://pooler.example.com:6543/postgres?sslmode=require&currentSchema=matoo_user",
            props["spring.datasource.url"],
        )
        assertEquals("postgres.abc", props["spring.datasource.username"])
        assertEquals("p@ss", props["spring.datasource.password"])
        assertEquals("matoo_user", props["spring.flyway.default-schema"])
        assertEquals("matoo_user", props["spring.jpa.properties.hibernate.default_schema"])
    }

    @Test
    fun `without a port or schema the defaults stay`() {
        val props = AppEnvironment.datasource("postgresql://u:p@localhost/userdb")

        assertEquals("jdbc:postgresql://localhost:5432/userdb", props["spring.datasource.url"])
        assertEquals(null, props["spring.flyway.default-schema"])
    }

    @Test
    fun `traces are sampled only when an OTLP endpoint is set`() {
        assertEquals("0.0", processed().getProperty(AppEnvironment.SAMPLING))
        assertEquals(
            null,
            processed(AppEnvironment.OTLP_ENDPOINT to "http://127.0.0.1:4318").getProperty(AppEnvironment.SAMPLING),
        )
    }

    @Test
    fun `without an endpoint a sample ratio is ignored`() {
        val env = processed("APP__TELEMETRY__OTLP__SAMPLE_RATIO" to "0.5", AppEnvironment.OTLP_ENDPOINT to " ")
        assertEquals("0.0", env.getProperty(AppEnvironment.SAMPLING))
    }

    private fun processed(vararg env: Pair<String, String>) =
        object : AbstractEnvironment() {}.also {
            it.propertySources.addFirst(MapPropertySource("test", mapOf(*env)))
            AppEnvironment().postProcessEnvironment(it, SpringApplication())
        }
}
