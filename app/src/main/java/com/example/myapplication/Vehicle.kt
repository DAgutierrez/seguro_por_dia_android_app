package com.example.myapplication

import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Vehicle(
    val id: Int? = null,
    @SerialName("plate_number")
    val plateNumber: String? = null,
    @SerialName("brand_id")
    val brandId: Int? = null,
    @SerialName("model_id")
    val modelId: Int? = null,
    val year: Int? = null,
    val type: String? = null,
    val vin: String? = null,
    val color: String? = null,
    @SerialName("fuel_type")
    val fuelType: String? = null,
    val mileage: Int? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null,
    @SerialName("person_id")
    val personId: Int? = null
) {
    // Helper para obtener la patente
    fun displayPlate(): String {
        return plateNumber ?: ""
    }
}

@Serializable
data class GetVehiclesResponse(
    @SerialName("user_id")
    val userId: String,
    @SerialName("person_id")
    val personId: Int,
    val vehicles: List<Vehicle>
)

@Serializable
data class CreateVehicleResponse(
    val success: Boolean,
    val data: List<Vehicle>
)

@Serializable
data class CreateInspectionRequest(
    @SerialName("quote_id")
    val quoteId: Long
)

@Serializable
data class Inspection(
    val id: Int,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("vehicle_id")
    val vehicleId: Int,
    @SerialName("person_id")
    val personId: Int,
    @SerialName("quote_id")
    val quoteId: Long,
    @SerialName("inspector_id")
    val inspectorId: Int,
    @SerialName("approved_date")
    val approvedDate: String? = null,
    val status: String,
    val location: String,
    val comments: String? = null
)

@Serializable
data class CreateInspectionResponse(
    val inspection: Inspection
)

@Serializable
data class InspectionViewImage(
    val id: Int,
    @SerialName("inspection_id")
    val inspectionId: Int,
    @SerialName("inspection_view_id")
    val inspectionViewId: Int,
    @SerialName("image_url")
    val imageUrl: String? = null,
    val status: String? = null,
    val comments: String? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null
)

@Serializable
data class UpdateInspectionViewImageRequest(
    @SerialName("image_url")
    val imageUrl: String
)

@Serializable
data class UpdateInspectionViewImageStatusRequest(
    val status: String,
    val comments: String
)

