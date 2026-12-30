package com.paulolevill.listen.mobile.data.social

import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import java.util.Locale

fun normalizeUsername(username: String?): String =
    username?.trim()?.lowercase(Locale.ROOT).orEmpty()

fun isSameUser(targetUsername: String, currentUsername: String?): Boolean {
    val target = normalizeUsername(targetUsername)
    val current = normalizeUsername(currentUsername)
    return target.isNotEmpty() && current.isNotEmpty() && target == current
}

fun filterOutCurrentUser(
    users: List<PublicUserResponse>,
    currentUsername: String?
): List<PublicUserResponse> {
    val current = normalizeUsername(currentUsername)
    if (current.isEmpty()) return users
    return users.filterNot { normalizeUsername(it.username) == current }
}

fun applyFollowToggleCounts(followersCount: Int, nowFollowing: Boolean): Int =
    (followersCount + if (nowFollowing) 1 else -1).coerceAtLeast(0)
