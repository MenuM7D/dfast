package dfast.app.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dfast.app.database.models.SearchHistoryItem

@Dao
interface SearchHistoryDao {
    @Query("SELECT * from searchHistory ORDER BY id DESC LIMIT 25")
    fun getAll() : List<SearchHistoryItem>

    @Query("SELECT * from searchHistory WHERE `query` COLLATE NOCASE ='%'||:keyword||'%'")
    fun getAllByKeyword(keyword: String) : List<SearchHistoryItem>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(newItem: SearchHistoryItem)

    @Query("DELETE FROM searchHistory")
    suspend fun deleteAll()

    @Query("DELETE FROM searchHistory WHERE `query`=:query")
    suspend fun delete(query: String)

    // the table has no unique index, so a plain insert cannot collapse a repeat of the same search; the write
    // drops the older copy first and this is the query it uses
    @Query("DELETE FROM searchHistory WHERE `query` COLLATE NOCASE = :query")
    suspend fun deleteByQuery(query: String)
}