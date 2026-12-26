package com.example.data

import kotlinx.coroutines.flow.Flow

class VaultRepository(private val vaultDao: VaultDao) {
    val accounts: Flow<List<VaultAccountEntity>> = vaultDao.observeAll()

    suspend fun getAllChronological(): List<VaultAccountEntity> = vaultDao.getAllChronological()

    suspend fun saveAccount(account: VaultAccountEntity): List<VaultAccountEntity> {
        val normalized = account.copy(dedupKey = "${account.phone}|${account.twoFaKey}")
        vaultDao.upsert(normalized)
        return vaultDao.getAllChronological()
    }

    suspend fun deleteById(id: Long) {
        vaultDao.deleteById(id)
    }

    suspend fun deleteAll() {
        vaultDao.deleteAll()
    }
}
