package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vault_accounts",
    indices = [Index(value = ["dedupKey"], unique = true)]
)
data class VaultAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dedupKey: String,
    val phone: String,
    val password: String,
    val twoFaKey: String,
    val initialGmail: String,
    val email: String,
    val username: String,
    val dobMonth: Int,
    val dobDay: Int,
    val dobYear: Int,
    val country: String,
    val tabLabel: String,
    val createdAt: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
)
