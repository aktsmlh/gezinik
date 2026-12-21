package org.mlhakts.gezinik.auto

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CanliNokta(
    val lat: Double,
    val lng: Double,
    val speedKmh: Float
)

data class GezinikCanliDurum(
    val isRecording: Boolean = false,
    val aktifTripId: Long = -1L,
    val aracAdi: String = "Otomobil",
    val toplamMesafeMetre: Double = 0.0,
    val anlikHizKmh: Float = 0f,
    val sonNokta: CanliNokta? = null,
    val rotaNoktalari: List<CanliNokta> = emptyList()
)

object GezinikAutoBridge {
    private val _durum = MutableStateFlow(GezinikCanliDurum())
    val durum: StateFlow<GezinikCanliDurum> = _durum.asStateFlow()

    fun kayitBasladi(tripId: Long, aracAdi: String) {
        _durum.value = GezinikCanliDurum(
            isRecording = true,
            aktifTripId = tripId,
            aracAdi = aracAdi
        )
    }

    fun yeniKonumGeldi(lat: Double, lng: Double, speedKmh: Float, toplamMesafeMetre: Double) {
        val nokta = CanliNokta(lat, lng, speedKmh)
        _durum.update { mevcut ->
            mevcut.copy(
                toplamMesafeMetre = toplamMesafeMetre,
                anlikHizKmh = speedKmh,
                sonNokta = nokta,
                rotaNoktalari = mevcut.rotaNoktalari + nokta
            )
        }
    }

    fun kayitDurdu() {
        _durum.update { it.copy(isRecording = false) }
    }
}