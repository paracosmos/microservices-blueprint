package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort
import com.matoo.user.domain.model.user.User

interface UserCommandPort : CommandPort<User> {
    fun deleteById(id: IdType)

    /** Gives the member the admin role; the only path that writes it besides scripts/db/grant-admin.sh. */
    fun grantAdmin(userId: IdType)
}
