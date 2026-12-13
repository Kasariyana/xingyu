package com.aichat.local.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MomentPostTest {

    @Test
    fun `single image path stays backward compatible`() {
        val post = MomentPost(authorId = "c1", authorName = "星晚", imagePath = "/data/img/a.jpg")
        assertEquals(listOf("/data/img/a.jpg"), post.imagePaths())
        assertEquals("/data/img/a.jpg", MomentPost.encodeImagePaths(listOf("/data/img/a.jpg")))
    }

    @Test
    fun `multi image paths encode and decode via JSONArray`() {
        val encoded = MomentPost.encodeImagePaths(listOf("/a.jpg", "/b.jpg", "/c.jpg"))
        val post = MomentPost(authorId = "c1", authorName = "星晚", imagePath = encoded)
        assertEquals(listOf("/a.jpg", "/b.jpg", "/c.jpg"), post.imagePaths())
    }

    @Test
    fun `empty image paths encode to null`() {
        assertNull(MomentPost.encodeImagePaths(emptyList()))
        assertEquals(emptyList<String>(), MomentPost(authorId = "c1", authorName = "星晚", imagePath = null).imagePaths())
    }
}
