package com.matoo.board.infrastructure.storage

import com.matoo.board.domain.model.StorageProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoragePropertiesTest {
    private val supabase =
        StorageProperties(
            enabled = true,
            provider = StorageProvider.SUPABASE,
            bucket = "files",
            supabase = StorageProperties.Supabase(url = "https://ref.supabase.co/", secretKey = "sb-key-value"),
        )

    @Test
    fun `supabase needs its url and key, and serves from its public path`() {
        assertEquals(emptyList(), supabase.missing())
        assertEquals("https://ref.supabase.co/storage/v1/object/public/files", supabase.publicBase())
        assertEquals(
            listOf("APP__STORAGE__BUCKET", "APP__STORAGE__SUPABASE__SECRET_KEY"),
            supabase.copy(bucket = "", supabase = supabase.supabase.copy(secretKey = "")).missing(),
        )
    }

    @Test
    fun `s3 serves from the bucket host, or the endpoint path, unless a base is set`() {
        val s3 = StorageProperties(provider = StorageProvider.S3, bucket = "files", s3 = StorageProperties.S3(region = "ap-northeast-2"))

        assertEquals(emptyList(), s3.missing())
        assertEquals("https://files.s3.ap-northeast-2.amazonaws.com", s3.publicBase())
        assertEquals("http://localhost:9000/files", s3.copy(s3 = s3.s3.copy(endpoint = "http://localhost:9000/")).publicBase())
        assertEquals("https://cdn.example", s3.copy(publicBaseUrl = "https://cdn.example/").publicBase())
    }

    @Test
    fun `s3 keys come as a pair`() {
        val half =
            StorageProperties(provider = StorageProvider.S3, bucket = "b", s3 = StorageProperties.S3(region = "r", accessKeyId = "id"))

        assertEquals(1, half.missing().size)
    }

    @Test
    fun `a publishable key or a plain http url is refused`() {
        assertEquals(1, supabase.copy(supabase = supabase.supabase.copy(secretKey = "sb_publishable_x")).missing().size)
        assertEquals(1, supabase.copy(supabase = supabase.supabase.copy(secretKey = "sb_secret_x")).missing().size)
        assertEquals(
            listOf("APP__STORAGE__SUPABASE__URL"),
            supabase.copy(supabase = supabase.supabase.copy(url = "http://ref.supabase.co")).missing(),
        )
        assertEquals(emptyList(), supabase.copy(supabase = supabase.supabase.copy(url = "http://localhost:54321")).missing())
        assertEquals(listOf("an https APP__STORAGE__PUBLIC_BASE_URL"), supabase.copy(publicBaseUrl = "http://cdn.example").missing())
        val s3 = StorageProperties(provider = StorageProvider.S3, bucket = "files", s3 = StorageProperties.S3(region = "r"))
        assertEquals(
            listOf("an https APP__STORAGE__S3__ENDPOINT"),
            s3.copy(s3 = s3.s3.copy(endpoint = "http://minio.internal:9000")).missing(),
        )
        assertEquals(emptyList(), s3.copy(s3 = s3.s3.copy(endpoint = "http://[::1]:9000")).missing())
    }

    @Test
    fun `secrets stay out of toString`() {
        val text = supabase.toString()

        assertFalse(text.contains("sb-key-value"))
        assertTrue(text.contains("****"))
    }
}
