package com.matoo.core.storage

import java.time.Duration

/** A removed object leaves the caches in front of the store within the hour. */
internal const val PUT_CACHE_CONTROL = "max-age=3600"

/** A put runs inside a client's request, so it ends before clients give up at 10 seconds. */
internal val PUT_TIMEOUT: Duration = Duration.parse("PT7S")
