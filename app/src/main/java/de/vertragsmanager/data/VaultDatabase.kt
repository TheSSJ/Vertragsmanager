package de.vertragsmanager.data

import android.content.Context
import androidx.room.*
import de.vertragsmanager.domain.*
import java.time.LocalDate
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "contracts")
data class ContractRow(@PrimaryKey val uuid: String, @Embedded val contract: Contract)

@Entity(
    tableName = "attachments",
    foreignKeys = [ForeignKey(entity = ContractRow::class, parentColumns = ["uuid"],
        childColumns = ["contractId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("contractId"), Index(value = ["fileId"], unique = true)]
)
data class Attachment(
    @PrimaryKey val id: String,
    val contractId: String,
    val fileId: String,
    val name: String,
    val mime: String
)

@Entity(tableName = "profile")
data class ProfileRow(@PrimaryKey val id: Int = 0, @Embedded val profile: Profile)

class Dates {
    @TypeConverter fun store(date: LocalDate?): String? = date?.toString()
    @TypeConverter fun load(value: String?): LocalDate? = value?.let(LocalDate::parse)
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM contracts") fun contracts(): List<ContractRow>
    @Query("SELECT * FROM attachments") fun attachments(): List<Attachment>
    @Query("SELECT * FROM profile WHERE id = 0") fun profile(): ProfileRow?
    @Upsert fun put(contract: ContractRow)
    @Upsert fun put(profile: ProfileRow)
    @Insert fun insert(attachment: Attachment)
    @Query("DELETE FROM contracts WHERE uuid = :id") fun removeContract(id: String)
    @Query("DELETE FROM attachments WHERE id = :id") fun removeAttachment(id: String)
    @Query("DELETE FROM contracts") fun clearContracts()
}

@Database(entities = [ContractRow::class, Attachment::class, ProfileRow::class], version = 1)
@TypeConverters(Dates::class)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vault(): VaultDao

    companion object {
        const val FILE = "vault.db"
        fun open(context: Context, password: ByteArray): VaultDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, VaultDatabase::class.java, FILE)
                .openHelperFactory(SupportOpenHelperFactory(password)).build()
        }
    }
}
