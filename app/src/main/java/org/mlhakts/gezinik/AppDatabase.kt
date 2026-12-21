package org.mlhakts.gezinik

import android.content.Context
import androidx.room.*

@Entity(tableName = "trips")
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateName: String,
    val vehicleName: String,
    val odemetutar: Int,
    val odemeyontemi: String
)

@Entity(tableName = "route_points", foreignKeys = [
    ForeignKey(entity = Trip::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE)
])
data class RoutePoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val lat: Double,
    val lng: Double,
    val speedKmh: Float,
    val pointTime: Long,
    val gX: Float,
    val gY: Float,
    val gZ: Float,
    val distanceMeters: Double, // YENİ: Noktanın kaydedildiği andaki mesafe
    val comment: String?
)

@Entity(tableName = "yakit")
data class yakit(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val lat: Double,
    val lng: Double,
    val dateName: String,
    val vehicleName: String,
    val tutar: Double,
    val litre: Double
)

data class odemeekrani(
    val odemetutar: Int,
    val odemeyontemi: String,
    val dateName: String,
    val vehicleName: String
)

@Dao
interface TripDao {
    @Insert
    suspend fun insertTrip(trip: Trip): Long

    @Insert
    suspend fun insertRoutePoint(point: RoutePoint)

    @Insert
    suspend fun insertyakit(yakit: yakit)

    @Query("SELECT * FROM trips ORDER BY id DESC")
    suspend fun getAllTrips(): List<Trip>

    @Query("SELECT * FROM route_points WHERE tripId = :tripId ORDER BY id ASC")
    suspend fun getRoutePoints(tripId: Long): List<RoutePoint>

    @Insert(onConflict = OnConflictStrategy.REPLACE) // Eğer aynı ID'li kayıt gelirse üzerine yazsın
    suspend fun insertRoutePoints(points: List<RoutePoint>)

    @Query("UPDATE trips SET odemetutar = :odemetutar, odemeyontemi = :odemeyontemi WHERE id = :id")
    suspend fun odemegiris(id: Long, odemetutar: Int, odemeyontemi: String)

    @Query("SELECT id FROM trips WHERE dateName = :datename")
    suspend fun odemetripid(datename: String): Long

    @Query("SELECT * FROM yakit WHERE dateName = :datename")
    suspend fun yakitkonum(datename: String): List<yakit>

    @Query("SELECT odemetutar, odemeyontemi, dateName, vehicleName FROM trips WHERE id = :id")
    suspend fun odemety(id: Long): List<odemeekrani>

    @Query("SELECT odemetutar, odemeyontemi, dateName, vehicleName FROM trips WHERE vehicleName = :vehicleNamef  AND dateName BETWEEN :tariha AND :tarihb")
    suspend fun tarihfiltre(tariha: String, tarihb: String, vehicleNamef: String): List<odemeekrani>

    @Query("SELECT * FROM yakit WHERE vehicleName = :vehicleNamef AND dateName BETWEEN :tariha AND :tarihb")
    suspend fun tarihyakit(tariha: String, tarihb: String, vehicleNamef: String): List<yakit>

    @Query("SELECT pointTime FROM route_points WHERE tripId = :tripId ORDER BY id DESC LIMIT 1")
    suspend fun tripStoptime(tripId: Long): Long?

    @Query("SELECT pointTime FROM route_points WHERE tripId = :tripId ORDER BY id ASC LIMIT 1")
    suspend fun tripStarttime(tripId: Long): Long?

    @Query("SELECT distanceMeters FROM route_points WHERE tripId = :tripId ORDER BY id DESC LIMIT 1")
    suspend fun tripdistance(tripId: Long): Double?

    @Query("SELECT speedKmh FROM route_points WHERE tripId = :tripId ORDER BY id ASC")
    suspend fun tripvelocity(tripId: Long): List<Float>

    @Query("SELECT pointTime FROM route_points WHERE tripId = :tripId ORDER BY id ASC")
    suspend fun tripvelocitytime(tripId: Long): List<Long>

    @Query("SELECT distanceMeters FROM route_points WHERE tripId = :tripId ORDER BY id ASC")
    suspend fun tripvelocitydist(tripId: Long): List<Double>

    @Query("UPDATE route_points SET speedKmh = :velocityn WHERE tripId = :tripId AND pointTime= :pointT")
    suspend fun tripvelocityc(tripId: Long, velocityn: Float, pointT: Long)

    @Query("DELETE FROM route_points WHERE tripId = :tripId")
    suspend fun deleteRoutePointsByTripId(tripId: Long)

    @Query("DELETE FROM trips WHERE id = :tripId")
    suspend fun deleteTripById(tripId: Long)
}

@Database(entities = [Trip::class, RoutePoint::class, yakit::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "trip_database"
                )
                    .fallbackToDestructiveMigration() //Tablo değiştiğinde çökmemesi için eski veriyi temizleyip yenisini kur
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}