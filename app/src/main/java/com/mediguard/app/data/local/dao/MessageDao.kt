package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mediguard.app.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("SELECT * FROM messages WHERE userId = :userId ORDER BY timestamp ASC")
    fun getAllMessages(userId: String): Flow<List<MessageEntity>>

    @Query("SELECT COUNT(*) FROM messages WHERE userId = :userId")
    suspend fun getLocalOnlyCount(userId: String): Int

    @Query("UPDATE messages SET userId = :targetUserId WHERE userId = :guestUserId")
    suspend fun claimGuestMessages(guestUserId: String, targetUserId: String): Int

    @Query("SELECT COUNT(*) FROM messages WHERE userId = :guestUserId")
    suspend fun getGuestMessagesCount(guestUserId: String): Int

    @Query("DELETE FROM messages WHERE userId = :userId")
    suspend fun deleteAllMessages(userId: String)
}
