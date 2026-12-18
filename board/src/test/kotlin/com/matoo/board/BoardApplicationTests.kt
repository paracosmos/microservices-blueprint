package com.matoo.board

import com.matoo.board.adapter.`in`.web.PostCacheFilter
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Profile
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

@SpringBootTest
@ActiveProfiles("test")
class BoardApplicationTests {
    @Autowired
    private lateinit var context: ApplicationContext

    @Test
    fun contextLoads() {
    }

    @Test
    fun `the post cache filter is registered`() {
        assertEquals(1, context.getBeansOfType(PostCacheFilter::class.java).size)
    }
}
