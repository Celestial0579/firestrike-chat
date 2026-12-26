// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.dto.ChatListItem

/**
 * When the history shows a chat as unread. The web app compares `last_read_at` with the last
 * change, but it marks chats as read over its live connection, which the app does not use: by
 * that rule every chat used in the app would look unread. So only chats explicitly marked as
 * unread (`last_read_at` 0, in the app or the web app) get the marker, until they are opened.
 */
object UnreadRule {
    fun isUnread(item: ChatListItem, viewedIds: Set<String>): Boolean =
        item.lastReadAt == 0.0 && item.id !in viewedIds
}
