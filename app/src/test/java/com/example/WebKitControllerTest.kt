package com.example

import com.example.engine.WebKitPageController
import org.junit.Assert.assertNull
import org.junit.Test

class WebKitControllerTest {
    @Test fun detachedControllerDoesNotCreateAnEngine() {
        val controller = WebKitPageController()
        controller.reload()
        controller.stopLoading()
        controller.scrollToTop()
        controller.findAllAsync("test")
        controller.findNext(true)
        controller.clearMatches()
        assertNull(controller.getWpe())
    }
}
