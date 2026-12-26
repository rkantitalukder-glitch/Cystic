package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_accounts ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<VaultAccountEntity>>

    @Query("SELECT * FROM vault_accounts ORDER BY createdAtMillis ASC")
    suspend fun getAllChronological(): List<VaultAccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: VaultAccountEntity): Long

    @Query("DELETE FROM vault_accounts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM vault_accounts")
    suspend fun deleteAll()
}
