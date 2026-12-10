package com.matoo.core.support.env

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
}
