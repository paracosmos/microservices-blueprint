package com.matoo.user.application.port.out

import com.matoo.user.domain.model.SupportedLocale

fun interface TemplateRendererPort {
    fun render(
        template: String,
        locale: SupportedLocale,
        variables: Map<String, Any?>,
    ): String
}
