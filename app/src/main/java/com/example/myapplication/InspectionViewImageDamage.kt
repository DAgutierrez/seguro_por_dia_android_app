package com.example.myapplication

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class InspectionViewImageDamage(
    val id: Long,
    @SerialName("created_at") val createdAt: String? = null,
    val part: String? = null,
    val description: String? = null,
    val severity: String? = null,
    val status: String? = null,
    @SerialName("inspection_view_image_id") val inspectionViewImageId: Long? = null
)


