package hu.filctoll.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [Session::class, LocationSample::class, Place::class, PlaceEvent::class, SubjectLimit::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao
    abstract fun samples(): SampleDao
    abstract fun places(): PlaceDao
    abstract fun placeEvents(): PlaceEventDao
    abstract fun limits(): SubjectLimitDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "filctoll.db"
                ).build().also { instance = it }
            }
    }
}
