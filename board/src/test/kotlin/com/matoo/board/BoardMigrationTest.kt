package com.matoo.board

import com.matoo.core.testsupport.PostgresTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertEquals

@PostgresTest
class BoardMigrationTest {
    @Autowired
    lateinit var jdbc: JdbcTemplate

    /** Starting the context applied them. */
    @Test
    fun `every migration applies to an empty database`() {
        assertEquals(0, jdbc.queryForObject("select count(*) from flyway_schema_history where not success", Int::class.java))
    }
}
