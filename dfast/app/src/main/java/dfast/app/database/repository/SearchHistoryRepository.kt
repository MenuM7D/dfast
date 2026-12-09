package dfast.app.database.repository

import dfast.app.database.dao.SearchHistoryDao
import dfast.app.database.models.SearchHistoryItem

class SearchHistoryRepository(private val searchHistoryDao: SearchHistoryDao) {
    fun getAll() : List<SearchHistoryItem> {
        return searchHistoryDao.getAll()
    }

    fun getAllByKeyword(keyword: String) : List<SearchHistoryItem> {
        return searchHistoryDao.getAllByKeyword(keyword)
    }

    suspend fun insert(query: String){
        // one row per query. The entity has no unique index on the query column, so the IGNORE conflict strategy
        // never fired and every submit added another copy: the same search six times in the list. The write drops
        // the older copy first, so the duplicate cannot be created at all (the reads also distinct as a guard).
        searchHistoryDao.deleteByQuery(query)
        searchHistoryDao.insert(SearchHistoryItem(0, query))
    }

    suspend fun deleteAll(){
        searchHistoryDao.deleteAll()
    }

    suspend fun delete(query: String){
        searchHistoryDao.delete(query)
    }
}