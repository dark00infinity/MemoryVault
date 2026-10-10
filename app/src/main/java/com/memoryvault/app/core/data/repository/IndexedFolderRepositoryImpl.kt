package com.memoryvault.app.core.data.repository

import com.memoryvault.app.core.data.room.IndexedFolderDao
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.core.data.room.toEntity
import com.memoryvault.app.core.domain.model.IndexedFolder
import com.memoryvault.app.core.domain.repository.IndexedFolderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IndexedFolderRepositoryImpl @Inject constructor(
    private val indexedFolderDao: IndexedFolderDao,
) : IndexedFolderRepository {

    override fun getFolders(): Flow<List<IndexedFolder>> =
        indexedFolderDao.getAllFolders().map { list -> list.map { it.toDomain() } }

    override suspend fun getFoldersOnce(): List<IndexedFolder> = withContext(Dispatchers.IO) {
        indexedFolderDao.getAllFoldersOnce().map { it.toDomain() }
    }

    override suspend fun addFolder(folder: IndexedFolder) = withContext(Dispatchers.IO) {
        indexedFolderDao.insertFolder(folder.toEntity())
    }

    override suspend fun removeFolder(uri: String) = withContext(Dispatchers.IO) {
        indexedFolderDao.deleteFolder(uri)
    }

    override suspend fun markScanned(uri: String, timestamp: Long) = withContext(Dispatchers.IO) {
        indexedFolderDao.updateLastScanDate(uri, timestamp)
    }
}
