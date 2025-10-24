package com.example.myapplication

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Quote(
    val id: Long? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("person_id")
    val personId: Int? = null,
    @SerialName("vehicle_id")
    val vehicleId: Int? = null,
    @SerialName("offer_value_uf")
    val offerValueUf: String? = null,
    @SerialName("offer_value_clp")
    val offerValueClp: String? = null
)

@Serializable
data class QuoteResponse(
    val quote: Quote? = null
)

