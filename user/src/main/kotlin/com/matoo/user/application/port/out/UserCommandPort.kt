package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort
import com.matoo.user.domain.model.user.User

interface UserCommandPort : CommandPort<User> {
    fun deleteById(id: IdType)

    /** Gives an active member the admin role; returns the rows updated. */
    fun grantAdmin(userId: IdType): Int

    /** Replaces [oldHash] with [newHash] and stamps password_changed_at; false if the member or hash changed. */
    fun updatePassword(
        userId: IdType,
        oldHash: String,
        newHash: String,
    ): Boolean
}
