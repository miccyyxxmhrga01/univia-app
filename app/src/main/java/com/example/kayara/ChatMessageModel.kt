package com.example.kayara

data class ChatMessageModel(
    val id: String = "",
    val senderId: String = "",
    val senderName: String = "",

    // "Admin", officer position (pananglitan "President"), o blangko kung regular member
    val senderRole: String = "",

    val senderPhotoUrl: String = "",
    val text: String = "",
    val timeMillis: Long = 0L,

    /** Pinned as the conversation's notice by its sender (the President, an officer or the Coordinator). */
    val pinned: Boolean = false,
    val pinnedAt: Long = 0L,

    /** Private photo references (ChatPhotos); [photoOnly] means [text] is only the "Sent a photo" fallback. */
    val imageRefs: List<String> = emptyList(),
    val photoOnly: Boolean = false
)
