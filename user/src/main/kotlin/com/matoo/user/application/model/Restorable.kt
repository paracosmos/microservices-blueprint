package com.matoo.user.application.model

import com.matoo.core.constant.IdType
import com.matoo.user.domain.model.SupportedLocale

/** A withdrawn member who can still come back. */
data class Restorable(
    val userId: IdType,
    val locale: SupportedLocale,
)
