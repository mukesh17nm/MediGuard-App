package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mediguard.app.data.local.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: UserEntity)

    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun getUserByEmail(email: String): UserEntity?
    
    @Query("SELECT * FROM users WHERE id = :userId LIMIT 1")
    suspend fun getUserById(userId: String): UserEntity?
    
    @Query("SELECT * FROM users WHERE id = :userId LIMIT 1")
    fun getUserFlow(userId: String): Flow<UserEntity?>

    @Query("SELECT COUNT(*) FROM users WHERE syncStatus != 'SYNCED' AND id = :userId")
    suspend fun getUnsyncedCount(userId: String): Int

    @Query("SELECT COUNT(*) FROM users WHERE syncStatus != 'SYNCED'")
    suspend fun getUnsyncedCountLegacy(): Int

    @Query("SELECT COUNT(*) FROM users WHERE syncStatus = 'LOCAL_ONLY' AND id = :userId")
    suspend fun getLocalOnlyCount(userId: String): Int

    @Query("SELECT COUNT(*) FROM users WHERE syncStatus = 'LOCAL_ONLY'")
    suspend fun getLocalOnlyCountLegacy(): Int

    @Query("SELECT * FROM users WHERE syncStatus != 'SYNCED' AND id = :userId")
    suspend fun getUnsyncedUsers(userId: String): List<UserEntity>

    @Query("SELECT * FROM users WHERE syncStatus != 'SYNCED'")
    suspend fun getUnsyncedUsersLegacy(): List<UserEntity>
}
