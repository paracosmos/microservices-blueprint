package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.domain.model.SupportedLocale

/** The language named [tag], or 400. */
fun supportedLocale(tag: String): SupportedLocale =
    SupportedLocale.parseOrNull(tag) ?: throw DomainException(ErrorCode.BAD_REQUEST, "unknown locale \"$tag\"")

/** The default language when [tag] is absent, 400 when it is unknown. */
fun localeOrDefault(tag: String?): SupportedLocale = tag?.let(::supportedLocale) ?: SupportedLocale.DEFAULT
