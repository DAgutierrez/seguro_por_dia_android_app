package com.example.myapplication

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Vehicle(
    val id: Int? = null,
    @SerialName("user_id")
    val userId: String? = null,
    val patente: String? = null,
    @SerialName("plate_number")
    val plateNumber: String? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null
) {
    // Helper para obtener la patente (puede venir como patente o plate_number)
    fun displayPlate(): String {
        return plateNumber ?: patente ?: ""
    }
}

@Serializable
data class CreateVehicleResponse(
    val success: Boolean,
    val data: List<Vehicle>
)

