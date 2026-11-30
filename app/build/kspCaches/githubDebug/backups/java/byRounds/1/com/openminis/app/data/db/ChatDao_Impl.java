package com.openminis.app.data.db;

import android.database.Cursor;
import android.os.CancellationSignal;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.CoroutinesRoom;
import androidx.room.EntityDeletionOrUpdateAdapter;
import androidx.room.EntityInsertionAdapter;
import androidx.room.RoomDatabase;
import androidx.room.RoomSQLiteQuery;
import androidx.room.SharedSQLiteStatement;
import androidx.room.util.CursorUtil;
import androidx.room.util.DBUtil;
import androidx.room.util.StringUtil;
import androidx.sqlite.db.SupportSQLiteQuery;
import androidx.sqlite.db.SupportSQLiteStatement;
import java.lang.Class;
import java.lang.Exception;
import java.lang.Integer;
import java.lang.Long;
import java.lang.Object;
import java.lang.Override;
import java.lang.String;
import java.lang.StringBuilder;
import java.lang.SuppressWarnings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import javax.annotation.processing.Generated;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlinx.coroutines.flow.Flow;

@Generated("androidx.room.RoomProcessor")
@SuppressWarnings({"unchecked", "deprecation"})
public final class ChatDao_Impl implements ChatDao {
  private final RoomDatabase __db;

  private final EntityInsertionAdapter<ChatSessionEntity> __insertionAdapterOfChatSessionEntity;

  private final EntityInsertionAdapter<FolderEntity> __insertionAdapterOfFolderEntity;

  private final EntityInsertionAdapter<MessageEntity> __insertionAdapterOfMessageEntity;

  private final EntityInsertionAdapter<CompactMarkerEntity> __insertionAdapterOfCompactMarkerEntity;

  private final EntityDeletionOrUpdateAdapter<CompactMarkerEntity> __updateAdapterOfCompactMarkerEntity;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSessionTitle;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSessionTitleAndCategory;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSessionCategory;

  private final SharedSQLiteStatement __preparedStmtOfTouchSession;

  private final SharedSQLiteStatement __preparedStmtOfUpdateLastMessage;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSessionModel;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSessionBinding;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSessionBindingOnly;

  private final SharedSQLiteStatement __preparedStmtOfDeleteSession;

  private final SharedSQLiteStatement __preparedStmtOfRenameFolder;

  private final SharedSQLiteStatement __preparedStmtOfSetFolderPinned;

  private final SharedSQLiteStatement __preparedStmtOfDeleteFolder;

  private final SharedSQLiteStatement __preparedStmtOfSetSessionFolder;

  private final SharedSQLiteStatement __preparedStmtOfSetSessionFolderIfUnfiled;

  private final SharedSQLiteStatement __preparedStmtOfClearFolderForSessions;

  private final SharedSQLiteStatement __preparedStmtOfDeleteMessages;

  private final SharedSQLiteStatement __preparedStmtOfDeleteMessagesAfter;

  private final SharedSQLiteStatement __preparedStmtOfUpdateMemoryEnabled;

  private final SharedSQLiteStatement __preparedStmtOfUpdateThinkingOverride;

  private final SharedSQLiteStatement __preparedStmtOfUpdatePinnedAt;

  private final SharedSQLiteStatement __preparedStmtOfUpdateSource;

  private final SharedSQLiteStatement __preparedStmtOfIncrementStreamInterruptCount;

  private final SharedSQLiteStatement __preparedStmtOfUpdateMessageParts;

  private final SharedSQLiteStatement __preparedStmtOfUpdateMessageErrorInfo;

  private final SharedSQLiteStatement __preparedStmtOfUpdateLastAssistantError;

  private final SharedSQLiteStatement __preparedStmtOfDeleteCompactMarkers;

  private final SharedSQLiteStatement __preparedStmtOfDeleteCompactMarker;

  public ChatDao_Impl(@NonNull final RoomDatabase __db) {
    this.__db = __db;
    this.__insertionAdapterOfChatSessionEntity = new EntityInsertionAdapter<ChatSessionEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `sessions` (`id`,`title`,`model_id`,`created_at`,`updated_at`,`category`,`last_message`,`model_binding`,`source`,`memory_enabled`,`pinned_at`,`edit_count`,`thinking_override`,`folder_id`,`parent_session_id`,`parent_tool_use_id`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ChatSessionEntity entity) {
        statement.bindString(1, entity.getId());
        if (entity.getTitle() == null) {
          statement.bindNull(2);
        } else {
          statement.bindString(2, entity.getTitle());
        }
        statement.bindString(3, entity.getModelId());
        statement.bindLong(4, entity.getCreatedAt());
        statement.bindLong(5, entity.getUpdatedAt());
        if (entity.getCategory() == null) {
          statement.bindNull(6);
        } else {
          statement.bindString(6, entity.getCategory());
        }
        if (entity.getLastMessage() == null) {
          statement.bindNull(7);
        } else {
          statement.bindString(7, entity.getLastMessage());
        }
        if (entity.getModelBinding() == null) {
          statement.bindNull(8);
        } else {
          statement.bindString(8, entity.getModelBinding());
        }
        if (entity.getSource() == null) {
          statement.bindNull(9);
        } else {
          statement.bindString(9, entity.getSource());
        }
        statement.bindLong(10, entity.getMemoryEnabled());
        if (entity.getPinnedAt() == null) {
          statement.bindNull(11);
        } else {
          statement.bindLong(11, entity.getPinnedAt());
        }
        statement.bindLong(12, entity.getEditCount());
        if (entity.getThinkingOverride() == null) {
          statement.bindNull(13);
        } else {
          statement.bindString(13, entity.getThinkingOverride());
        }
        if (entity.getFolderId() == null) {
          statement.bindNull(14);
        } else {
          statement.bindString(14, entity.getFolderId());
        }
        if (entity.getParentSessionId() == null) {
          statement.bindNull(15);
        } else {
          statement.bindString(15, entity.getParentSessionId());
        }
        if (entity.getParentToolUseId() == null) {
          statement.bindNull(16);
        } else {
          statement.bindString(16, entity.getParentToolUseId());
        }
      }
    };
    this.__insertionAdapterOfFolderEntity = new EntityInsertionAdapter<FolderEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `folders` (`id`,`name`,`icon`,`color`,`origin`,`sort_index`,`pinned_at`,`description`,`created_at`,`updated_at`) VALUES (?,?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final FolderEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getName());
        if (entity.getIcon() == null) {
          statement.bindNull(3);
        } else {
          statement.bindString(3, entity.getIcon());
        }
        if (entity.getColor() == null) {
          statement.bindNull(4);
        } else {
          statement.bindString(4, entity.getColor());
        }
        statement.bindString(5, entity.getOrigin());
        statement.bindLong(6, entity.getSortIndex());
        if (entity.getPinnedAt() == null) {
          statement.bindNull(7);
        } else {
          statement.bindLong(7, entity.getPinnedAt());
        }
        if (entity.getDescription() == null) {
          statement.bindNull(8);
        } else {
          statement.bindString(8, entity.getDescription());
        }
        statement.bindLong(9, entity.getCreatedAt());
        statement.bindLong(10, entity.getUpdatedAt());
      }
    };
    this.__insertionAdapterOfMessageEntity = new EntityInsertionAdapter<MessageEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `messages` (`id`,`session_id`,`role`,`parts_json`,`created_at`,`token_usage`,`sort_order`,`reasoning_content`,`stream_interrupt_count`,`updated_at`,`error_info`,`model_id`,`model_display_name`,`provider_type`,`provider_instance_id`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final MessageEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getSessionId());
        statement.bindString(3, entity.getRole());
        statement.bindString(4, entity.getPartsJson());
        statement.bindLong(5, entity.getCreatedAt());
        if (entity.getTokenUsage() == null) {
          statement.bindNull(6);
        } else {
          statement.bindString(6, entity.getTokenUsage());
        }
        statement.bindLong(7, entity.getSortOrder());
        if (entity.getReasoningContent() == null) {
          statement.bindNull(8);
        } else {
          statement.bindString(8, entity.getReasoningContent());
        }
        statement.bindLong(9, entity.getStreamInterruptCount());
        if (entity.getUpdatedAt() == null) {
          statement.bindNull(10);
        } else {
          statement.bindLong(10, entity.getUpdatedAt());
        }
        if (entity.getErrorInfo() == null) {
          statement.bindNull(11);
        } else {
          statement.bindString(11, entity.getErrorInfo());
        }
        if (entity.getModelId() == null) {
          statement.bindNull(12);
        } else {
          statement.bindString(12, entity.getModelId());
        }
        if (entity.getModelDisplayName() == null) {
          statement.bindNull(13);
        } else {
          statement.bindString(13, entity.getModelDisplayName());
        }
        if (entity.getProviderType() == null) {
          statement.bindNull(14);
        } else {
          statement.bindString(14, entity.getProviderType());
        }
        if (entity.getProviderInstanceId() == null) {
          statement.bindNull(15);
        } else {
          statement.bindString(15, entity.getProviderInstanceId());
        }
      }
    };
    this.__insertionAdapterOfCompactMarkerEntity = new EntityInsertionAdapter<CompactMarkerEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR ABORT INTO `compact_markers` (`id`,`session_id`,`summary`,`first_kept_sort_order`,`compacted_count`,`created_at`,`ui_boundary_sort_order`,`boundary_message_id`,`first_kept_message_id`,`last_compacted_message_id`,`version`) VALUES (?,?,?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final CompactMarkerEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getSessionId());
        statement.bindString(3, entity.getSummary());
        statement.bindLong(4, entity.getFirstKeptSortOrder());
        statement.bindLong(5, entity.getCompactedCount());
        statement.bindLong(6, entity.getCreatedAt());
        if (entity.getUiBoundarySortOrder() == null) {
          statement.bindNull(7);
        } else {
          statement.bindLong(7, entity.getUiBoundarySortOrder());
        }
        if (entity.getBoundaryMessageId() == null) {
          statement.bindNull(8);
        } else {
          statement.bindString(8, entity.getBoundaryMessageId());
        }
        if (entity.getFirstKeptMessageId() == null) {
          statement.bindNull(9);
        } else {
          statement.bindString(9, entity.getFirstKeptMessageId());
        }
        if (entity.getLastCompactedMessageId() == null) {
          statement.bindNull(10);
        } else {
          statement.bindString(10, entity.getLastCompactedMessageId());
        }
        statement.bindLong(11, entity.getVersion());
      }
    };
    this.__updateAdapterOfCompactMarkerEntity = new EntityDeletionOrUpdateAdapter<CompactMarkerEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "UPDATE OR ABORT `compact_markers` SET `id` = ?,`session_id` = ?,`summary` = ?,`first_kept_sort_order` = ?,`compacted_count` = ?,`created_at` = ?,`ui_boundary_sort_order` = ?,`boundary_message_id` = ?,`first_kept_message_id` = ?,`last_compacted_message_id` = ?,`version` = ? WHERE `id` = ?";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final CompactMarkerEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getSessionId());
        statement.bindString(3, entity.getSummary());
        statement.bindLong(4, entity.getFirstKeptSortOrder());
        statement.bindLong(5, entity.getCompactedCount());
        statement.bindLong(6, entity.getCreatedAt());
        if (entity.getUiBoundarySortOrder() == null) {
          statement.bindNull(7);
        } else {
          statement.bindLong(7, entity.getUiBoundarySortOrder());
        }
        if (entity.getBoundaryMessageId() == null) {
          statement.bindNull(8);
        } else {
          statement.bindString(8, entity.getBoundaryMessageId());
        }
        if (entity.getFirstKeptMessageId() == null) {
          statement.bindNull(9);
        } else {
          statement.bindString(9, entity.getFirstKeptMessageId());
        }
        if (entity.getLastCompactedMessageId() == null) {
          statement.bindNull(10);
        } else {
          statement.bindString(10, entity.getLastCompactedMessageId());
        }
        statement.bindLong(11, entity.getVersion());
        statement.bindString(12, entity.getId());
      }
    };
    this.__preparedStmtOfUpdateSessionTitle = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET title = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateSessionTitleAndCategory = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET title = ?, category = COALESCE(?, category), updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateSessionCategory = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET category = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfTouchSession = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateLastMessage = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET last_message = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateSessionModel = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET model_id = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateSessionBinding = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET model_binding = ?, model_id = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateSessionBindingOnly = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET model_binding = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteSession = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM sessions WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfRenameFolder = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "\n"
                + "        UPDATE folders\n"
                + "        SET name = ?,\n"
                + "            description = COALESCE(?, description),\n"
                + "            updated_at = ?\n"
                + "        WHERE id = ?\n"
                + "        ";
        return _query;
      }
    };
    this.__preparedStmtOfSetFolderPinned = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE folders SET pinned_at = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteFolder = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM folders WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfSetSessionFolder = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET folder_id = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfSetSessionFolderIfUnfiled = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET folder_id = ? WHERE id = ? AND folder_id IS NULL";
        return _query;
      }
    };
    this.__preparedStmtOfClearFolderForSessions = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET folder_id = NULL WHERE folder_id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteMessages = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM messages WHERE session_id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteMessagesAfter = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM messages WHERE session_id = ? AND sort_order >= ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateMemoryEnabled = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET memory_enabled = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateThinkingOverride = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET thinking_override = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdatePinnedAt = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET pinned_at = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateSource = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE sessions SET source = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfIncrementStreamInterruptCount = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE messages SET stream_interrupt_count = stream_interrupt_count + 1, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateMessageParts = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE messages SET parts_json = ?, updated_at = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateMessageErrorInfo = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "UPDATE messages SET error_info = ? WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfUpdateLastAssistantError = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "\n"
                + "        UPDATE messages SET error_info = ?\n"
                + "        WHERE id = (\n"
                + "            SELECT id FROM messages\n"
                + "            WHERE session_id = ? AND role = 'assistant'\n"
                + "            ORDER BY sort_order DESC LIMIT 1\n"
                + "        )\n"
                + "    ";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteCompactMarkers = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM compact_markers WHERE session_id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteCompactMarker = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM compact_markers WHERE id = ?";
        return _query;
      }
    };
  }

  @Override
  public Object insertSession(final ChatSessionEntity session,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfChatSessionEntity.insert(session);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object insertFolder(final FolderEntity folder,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfFolderEntity.insert(folder);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object insertMessage(final MessageEntity message,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfMessageEntity.insert(message);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object insertCompactMarker(final CompactMarkerEntity marker,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfCompactMarkerEntity.insert(marker);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object updateCompactMarker(final CompactMarkerEntity marker,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __updateAdapterOfCompactMarkerEntity.handle(marker);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSessionTitle(final String id, final String title, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSessionTitle.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, title);
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSessionTitle.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSessionTitleAndCategory(final String id, final String title,
      final String category, final long updatedAt, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSessionTitleAndCategory.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, title);
        _argIndex = 2;
        if (category == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, category);
        }
        _argIndex = 3;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 4;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSessionTitleAndCategory.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSessionCategory(final String id, final String category, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSessionCategory.acquire();
        int _argIndex = 1;
        if (category == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, category);
        }
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSessionCategory.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object touchSession(final String id, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfTouchSession.acquire();
        int _argIndex = 1;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 2;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfTouchSession.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateLastMessage(final String id, final String preview, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateLastMessage.acquire();
        int _argIndex = 1;
        if (preview == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, preview);
        }
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateLastMessage.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSessionModel(final String id, final String modelId, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSessionModel.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, modelId);
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSessionModel.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSessionBinding(final String id, final String binding, final String modelId,
      final long updatedAt, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSessionBinding.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, binding);
        _argIndex = 2;
        _stmt.bindString(_argIndex, modelId);
        _argIndex = 3;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 4;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSessionBinding.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSessionBindingOnly(final String id, final String binding,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSessionBindingOnly.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, binding);
        _argIndex = 2;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSessionBindingOnly.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteSession(final String id, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteSession.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfDeleteSession.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object renameFolder(final String id, final String name, final String description,
      final long updatedAt, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfRenameFolder.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, name);
        _argIndex = 2;
        if (description == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, description);
        }
        _argIndex = 3;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 4;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfRenameFolder.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object setFolderPinned(final String id, final Long pinnedAt, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfSetFolderPinned.acquire();
        int _argIndex = 1;
        if (pinnedAt == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindLong(_argIndex, pinnedAt);
        }
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfSetFolderPinned.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteFolder(final String id, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteFolder.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfDeleteFolder.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object setSessionFolder(final String sessionId, final String folderId,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfSetSessionFolder.acquire();
        int _argIndex = 1;
        if (folderId == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, folderId);
        }
        _argIndex = 2;
        _stmt.bindString(_argIndex, sessionId);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfSetSessionFolder.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object setSessionFolderIfUnfiled(final String sessionId, final String folderId,
      final Continuation<? super Integer> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfSetSessionFolderIfUnfiled.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, folderId);
        _argIndex = 2;
        _stmt.bindString(_argIndex, sessionId);
        try {
          __db.beginTransaction();
          try {
            final Integer _result = _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return _result;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfSetSessionFolderIfUnfiled.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object clearFolderForSessions(final String folderId,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfClearFolderForSessions.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, folderId);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfClearFolderForSessions.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteMessages(final String sessionId,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteMessages.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, sessionId);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfDeleteMessages.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteMessagesAfter(final String sessionId, final int keepCount,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteMessagesAfter.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, sessionId);
        _argIndex = 2;
        _stmt.bindLong(_argIndex, keepCount);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfDeleteMessagesAfter.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateMemoryEnabled(final String id, final int enabled, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateMemoryEnabled.acquire();
        int _argIndex = 1;
        _stmt.bindLong(_argIndex, enabled);
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateMemoryEnabled.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateThinkingOverride(final String id, final String value, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateThinkingOverride.acquire();
        int _argIndex = 1;
        if (value == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, value);
        }
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateThinkingOverride.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updatePinnedAt(final String id, final Long pinnedAt, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdatePinnedAt.acquire();
        int _argIndex = 1;
        if (pinnedAt == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindLong(_argIndex, pinnedAt);
        }
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdatePinnedAt.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateSource(final String id, final String source,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateSource.acquire();
        int _argIndex = 1;
        if (source == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, source);
        }
        _argIndex = 2;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateSource.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object incrementStreamInterruptCount(final String id, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfIncrementStreamInterruptCount.acquire();
        int _argIndex = 1;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 2;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfIncrementStreamInterruptCount.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateMessageParts(final String id, final String partsJson, final long updatedAt,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateMessageParts.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, partsJson);
        _argIndex = 2;
        _stmt.bindLong(_argIndex, updatedAt);
        _argIndex = 3;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateMessageParts.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateMessageErrorInfo(final String messageId, final String errorInfo,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateMessageErrorInfo.acquire();
        int _argIndex = 1;
        if (errorInfo == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, errorInfo);
        }
        _argIndex = 2;
        _stmt.bindString(_argIndex, messageId);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateMessageErrorInfo.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object updateLastAssistantError(final String sessionId, final String errorInfo,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfUpdateLastAssistantError.acquire();
        int _argIndex = 1;
        if (errorInfo == null) {
          _stmt.bindNull(_argIndex);
        } else {
          _stmt.bindString(_argIndex, errorInfo);
        }
        _argIndex = 2;
        _stmt.bindString(_argIndex, sessionId);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfUpdateLastAssistantError.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteCompactMarkers(final String sessionId,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteCompactMarkers.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, sessionId);
        try {
          __db.beginTransaction();
          try {
            _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return Unit.INSTANCE;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfDeleteCompactMarkers.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteCompactMarker(final String id,
      final Continuation<? super Integer> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteCompactMarker.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, id);
        try {
          __db.beginTransaction();
          try {
            final Integer _result = _stmt.executeUpdateDelete();
            __db.setTransactionSuccessful();
            return _result;
          } finally {
            __db.endTransaction();
          }
        } finally {
          __preparedStmtOfDeleteCompactMarker.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Flow<List<ChatSessionEntity>> observeSessions() {
    final String _sql = "SELECT * FROM sessions ORDER BY updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    return CoroutinesRoom.createFlow(__db, false, new String[] {"sessions"}, new Callable<List<ChatSessionEntity>>() {
      @Override
      @NonNull
      public List<ChatSessionEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndexOrThrow(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndexOrThrow(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndexOrThrow(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndexOrThrow(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndexOrThrow(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndexOrThrow(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndexOrThrow(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_tool_use_id");
          final List<ChatSessionEntity> _result = new ArrayList<ChatSessionEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ChatSessionEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpModelId;
            _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            final String _tmpLastMessage;
            if (_cursor.isNull(_cursorIndexOfLastMessage)) {
              _tmpLastMessage = null;
            } else {
              _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
            }
            final String _tmpModelBinding;
            if (_cursor.isNull(_cursorIndexOfModelBinding)) {
              _tmpModelBinding = null;
            } else {
              _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
            }
            final String _tmpSource;
            if (_cursor.isNull(_cursorIndexOfSource)) {
              _tmpSource = null;
            } else {
              _tmpSource = _cursor.getString(_cursorIndexOfSource);
            }
            final int _tmpMemoryEnabled;
            _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final int _tmpEditCount;
            _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            final String _tmpThinkingOverride;
            if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
              _tmpThinkingOverride = null;
            } else {
              _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
            }
            final String _tmpFolderId;
            if (_cursor.isNull(_cursorIndexOfFolderId)) {
              _tmpFolderId = null;
            } else {
              _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            }
            final String _tmpParentSessionId;
            if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
              _tmpParentSessionId = null;
            } else {
              _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
            }
            final String _tmpParentToolUseId;
            if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
              _tmpParentToolUseId = null;
            } else {
              _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
            }
            _item = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }

      @Override
      protected void finalize() {
        _statement.release();
      }
    });
  }

  @Override
  public Object listSessions(final Continuation<? super List<ChatSessionEntity>> $completion) {
    final String _sql = "SELECT * FROM sessions ORDER BY updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ChatSessionEntity>>() {
      @Override
      @NonNull
      public List<ChatSessionEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndexOrThrow(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndexOrThrow(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndexOrThrow(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndexOrThrow(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndexOrThrow(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndexOrThrow(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndexOrThrow(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_tool_use_id");
          final List<ChatSessionEntity> _result = new ArrayList<ChatSessionEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ChatSessionEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpModelId;
            _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            final String _tmpLastMessage;
            if (_cursor.isNull(_cursorIndexOfLastMessage)) {
              _tmpLastMessage = null;
            } else {
              _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
            }
            final String _tmpModelBinding;
            if (_cursor.isNull(_cursorIndexOfModelBinding)) {
              _tmpModelBinding = null;
            } else {
              _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
            }
            final String _tmpSource;
            if (_cursor.isNull(_cursorIndexOfSource)) {
              _tmpSource = null;
            } else {
              _tmpSource = _cursor.getString(_cursorIndexOfSource);
            }
            final int _tmpMemoryEnabled;
            _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final int _tmpEditCount;
            _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            final String _tmpThinkingOverride;
            if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
              _tmpThinkingOverride = null;
            } else {
              _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
            }
            final String _tmpFolderId;
            if (_cursor.isNull(_cursorIndexOfFolderId)) {
              _tmpFolderId = null;
            } else {
              _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            }
            final String _tmpParentSessionId;
            if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
              _tmpParentSessionId = null;
            } else {
              _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
            }
            final String _tmpParentToolUseId;
            if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
              _tmpParentToolUseId = null;
            } else {
              _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
            }
            _item = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object listRecentMovableSessions(final String excludeId, final int limit,
      final Continuation<? super List<ChatSessionEntity>> $completion) {
    final String _sql = "SELECT * FROM sessions WHERE parent_session_id IS NULL AND id != ? ORDER BY updated_at DESC LIMIT ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 2);
    int _argIndex = 1;
    _statement.bindString(_argIndex, excludeId);
    _argIndex = 2;
    _statement.bindLong(_argIndex, limit);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ChatSessionEntity>>() {
      @Override
      @NonNull
      public List<ChatSessionEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndexOrThrow(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndexOrThrow(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndexOrThrow(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndexOrThrow(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndexOrThrow(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndexOrThrow(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndexOrThrow(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_tool_use_id");
          final List<ChatSessionEntity> _result = new ArrayList<ChatSessionEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ChatSessionEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpModelId;
            _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            final String _tmpLastMessage;
            if (_cursor.isNull(_cursorIndexOfLastMessage)) {
              _tmpLastMessage = null;
            } else {
              _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
            }
            final String _tmpModelBinding;
            if (_cursor.isNull(_cursorIndexOfModelBinding)) {
              _tmpModelBinding = null;
            } else {
              _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
            }
            final String _tmpSource;
            if (_cursor.isNull(_cursorIndexOfSource)) {
              _tmpSource = null;
            } else {
              _tmpSource = _cursor.getString(_cursorIndexOfSource);
            }
            final int _tmpMemoryEnabled;
            _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final int _tmpEditCount;
            _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            final String _tmpThinkingOverride;
            if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
              _tmpThinkingOverride = null;
            } else {
              _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
            }
            final String _tmpFolderId;
            if (_cursor.isNull(_cursorIndexOfFolderId)) {
              _tmpFolderId = null;
            } else {
              _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            }
            final String _tmpParentSessionId;
            if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
              _tmpParentSessionId = null;
            } else {
              _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
            }
            final String _tmpParentToolUseId;
            if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
              _tmpParentToolUseId = null;
            } else {
              _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
            }
            _item = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object getSession(final String id,
      final Continuation<? super ChatSessionEntity> $completion) {
    final String _sql = "SELECT * FROM sessions WHERE id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, id);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<ChatSessionEntity>() {
      @Override
      @Nullable
      public ChatSessionEntity call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndexOrThrow(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndexOrThrow(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndexOrThrow(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndexOrThrow(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndexOrThrow(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndexOrThrow(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndexOrThrow(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_tool_use_id");
          final ChatSessionEntity _result;
          if (_cursor.moveToFirst()) {
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpModelId;
            _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            final String _tmpLastMessage;
            if (_cursor.isNull(_cursorIndexOfLastMessage)) {
              _tmpLastMessage = null;
            } else {
              _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
            }
            final String _tmpModelBinding;
            if (_cursor.isNull(_cursorIndexOfModelBinding)) {
              _tmpModelBinding = null;
            } else {
              _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
            }
            final String _tmpSource;
            if (_cursor.isNull(_cursorIndexOfSource)) {
              _tmpSource = null;
            } else {
              _tmpSource = _cursor.getString(_cursorIndexOfSource);
            }
            final int _tmpMemoryEnabled;
            _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final int _tmpEditCount;
            _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            final String _tmpThinkingOverride;
            if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
              _tmpThinkingOverride = null;
            } else {
              _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
            }
            final String _tmpFolderId;
            if (_cursor.isNull(_cursorIndexOfFolderId)) {
              _tmpFolderId = null;
            } else {
              _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            }
            final String _tmpParentSessionId;
            if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
              _tmpParentSessionId = null;
            } else {
              _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
            }
            final String _tmpParentToolUseId;
            if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
              _tmpParentToolUseId = null;
            } else {
              _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
            }
            _result = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Flow<SessionTitleRow> observeSessionTitle(final String id) {
    final String _sql = "SELECT title, category FROM sessions WHERE id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, id);
    return CoroutinesRoom.createFlow(__db, false, new String[] {"sessions"}, new Callable<SessionTitleRow>() {
      @Override
      @Nullable
      public SessionTitleRow call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfTitle = 0;
          final int _cursorIndexOfCategory = 1;
          final SessionTitleRow _result;
          if (_cursor.moveToFirst()) {
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            _result = new SessionTitleRow(_tmpTitle,_tmpCategory);
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }

      @Override
      protected void finalize() {
        _statement.release();
      }
    });
  }

  @Override
  public Object sessionsWithBindingLike(final String needle,
      final Continuation<? super List<ChatSessionEntity>> $completion) {
    final String _sql = "SELECT * FROM sessions WHERE model_binding LIKE '%' || ? || '%'";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, needle);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ChatSessionEntity>>() {
      @Override
      @NonNull
      public List<ChatSessionEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndexOrThrow(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndexOrThrow(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndexOrThrow(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndexOrThrow(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndexOrThrow(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndexOrThrow(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndexOrThrow(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_tool_use_id");
          final List<ChatSessionEntity> _result = new ArrayList<ChatSessionEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ChatSessionEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpModelId;
            _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            final String _tmpLastMessage;
            if (_cursor.isNull(_cursorIndexOfLastMessage)) {
              _tmpLastMessage = null;
            } else {
              _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
            }
            final String _tmpModelBinding;
            if (_cursor.isNull(_cursorIndexOfModelBinding)) {
              _tmpModelBinding = null;
            } else {
              _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
            }
            final String _tmpSource;
            if (_cursor.isNull(_cursorIndexOfSource)) {
              _tmpSource = null;
            } else {
              _tmpSource = _cursor.getString(_cursorIndexOfSource);
            }
            final int _tmpMemoryEnabled;
            _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final int _tmpEditCount;
            _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            final String _tmpThinkingOverride;
            if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
              _tmpThinkingOverride = null;
            } else {
              _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
            }
            final String _tmpFolderId;
            if (_cursor.isNull(_cursorIndexOfFolderId)) {
              _tmpFolderId = null;
            } else {
              _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            }
            final String _tmpParentSessionId;
            if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
              _tmpParentSessionId = null;
            } else {
              _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
            }
            final String _tmpParentToolUseId;
            if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
              _tmpParentToolUseId = null;
            } else {
              _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
            }
            _item = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object childSessionIds(final String parentId,
      final Continuation<? super List<String>> $completion) {
    final String _sql = "SELECT id FROM sessions WHERE parent_session_id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, parentId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<String>>() {
      @Override
      @NonNull
      public List<String> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final List<String> _result = new ArrayList<String>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final String _item;
            _item = _cursor.getString(0);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object childSessionCount(final Continuation<? super Integer> $completion) {
    final String _sql = "SELECT COUNT(*) FROM sessions WHERE parent_session_id IS NOT NULL";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Integer _result;
          if (_cursor.moveToFirst()) {
            final int _tmp;
            _tmp = _cursor.getInt(0);
            _result = _tmp;
          } else {
            _result = 0;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object orphanChildSessionIds(final long olderThanMs,
      final Continuation<? super List<String>> $completion) {
    final String _sql = "\n"
            + "        SELECT id FROM sessions c\n"
            + "        WHERE c.parent_session_id IS NOT NULL\n"
            + "          AND c.parent_session_id != ''\n"
            + "          AND c.updated_at < ?\n"
            + "          AND NOT EXISTS (SELECT 1 FROM sessions p WHERE p.id = c.parent_session_id)\n"
            + "        ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindLong(_argIndex, olderThanMs);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<String>>() {
      @Override
      @NonNull
      public List<String> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final List<String> _result = new ArrayList<String>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final String _item;
            _item = _cursor.getString(0);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Flow<List<FolderEntity>> observeFolders() {
    final String _sql = "SELECT * FROM folders WHERE id != '' ORDER BY updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    return CoroutinesRoom.createFlow(__db, false, new String[] {"folders"}, new Callable<List<FolderEntity>>() {
      @Override
      @NonNull
      public List<FolderEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfName = CursorUtil.getColumnIndexOrThrow(_cursor, "name");
          final int _cursorIndexOfIcon = CursorUtil.getColumnIndexOrThrow(_cursor, "icon");
          final int _cursorIndexOfColor = CursorUtil.getColumnIndexOrThrow(_cursor, "color");
          final int _cursorIndexOfOrigin = CursorUtil.getColumnIndexOrThrow(_cursor, "origin");
          final int _cursorIndexOfSortIndex = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_index");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfDescription = CursorUtil.getColumnIndexOrThrow(_cursor, "description");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final List<FolderEntity> _result = new ArrayList<FolderEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final FolderEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpName;
            _tmpName = _cursor.getString(_cursorIndexOfName);
            final String _tmpIcon;
            if (_cursor.isNull(_cursorIndexOfIcon)) {
              _tmpIcon = null;
            } else {
              _tmpIcon = _cursor.getString(_cursorIndexOfIcon);
            }
            final String _tmpColor;
            if (_cursor.isNull(_cursorIndexOfColor)) {
              _tmpColor = null;
            } else {
              _tmpColor = _cursor.getString(_cursorIndexOfColor);
            }
            final String _tmpOrigin;
            _tmpOrigin = _cursor.getString(_cursorIndexOfOrigin);
            final int _tmpSortIndex;
            _tmpSortIndex = _cursor.getInt(_cursorIndexOfSortIndex);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final String _tmpDescription;
            if (_cursor.isNull(_cursorIndexOfDescription)) {
              _tmpDescription = null;
            } else {
              _tmpDescription = _cursor.getString(_cursorIndexOfDescription);
            }
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            _item = new FolderEntity(_tmpId,_tmpName,_tmpIcon,_tmpColor,_tmpOrigin,_tmpSortIndex,_tmpPinnedAt,_tmpDescription,_tmpCreatedAt,_tmpUpdatedAt);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }

      @Override
      protected void finalize() {
        _statement.release();
      }
    });
  }

  @Override
  public Object listFolders(final Continuation<? super List<FolderEntity>> $completion) {
    final String _sql = "SELECT * FROM folders WHERE id != '' ORDER BY updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<FolderEntity>>() {
      @Override
      @NonNull
      public List<FolderEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfName = CursorUtil.getColumnIndexOrThrow(_cursor, "name");
          final int _cursorIndexOfIcon = CursorUtil.getColumnIndexOrThrow(_cursor, "icon");
          final int _cursorIndexOfColor = CursorUtil.getColumnIndexOrThrow(_cursor, "color");
          final int _cursorIndexOfOrigin = CursorUtil.getColumnIndexOrThrow(_cursor, "origin");
          final int _cursorIndexOfSortIndex = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_index");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfDescription = CursorUtil.getColumnIndexOrThrow(_cursor, "description");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final List<FolderEntity> _result = new ArrayList<FolderEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final FolderEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpName;
            _tmpName = _cursor.getString(_cursorIndexOfName);
            final String _tmpIcon;
            if (_cursor.isNull(_cursorIndexOfIcon)) {
              _tmpIcon = null;
            } else {
              _tmpIcon = _cursor.getString(_cursorIndexOfIcon);
            }
            final String _tmpColor;
            if (_cursor.isNull(_cursorIndexOfColor)) {
              _tmpColor = null;
            } else {
              _tmpColor = _cursor.getString(_cursorIndexOfColor);
            }
            final String _tmpOrigin;
            _tmpOrigin = _cursor.getString(_cursorIndexOfOrigin);
            final int _tmpSortIndex;
            _tmpSortIndex = _cursor.getInt(_cursorIndexOfSortIndex);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final String _tmpDescription;
            if (_cursor.isNull(_cursorIndexOfDescription)) {
              _tmpDescription = null;
            } else {
              _tmpDescription = _cursor.getString(_cursorIndexOfDescription);
            }
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            _item = new FolderEntity(_tmpId,_tmpName,_tmpIcon,_tmpColor,_tmpOrigin,_tmpSortIndex,_tmpPinnedAt,_tmpDescription,_tmpCreatedAt,_tmpUpdatedAt);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object getFolder(final String id, final Continuation<? super FolderEntity> $completion) {
    final String _sql = "SELECT * FROM folders WHERE id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, id);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<FolderEntity>() {
      @Override
      @Nullable
      public FolderEntity call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfName = CursorUtil.getColumnIndexOrThrow(_cursor, "name");
          final int _cursorIndexOfIcon = CursorUtil.getColumnIndexOrThrow(_cursor, "icon");
          final int _cursorIndexOfColor = CursorUtil.getColumnIndexOrThrow(_cursor, "color");
          final int _cursorIndexOfOrigin = CursorUtil.getColumnIndexOrThrow(_cursor, "origin");
          final int _cursorIndexOfSortIndex = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_index");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfDescription = CursorUtil.getColumnIndexOrThrow(_cursor, "description");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final FolderEntity _result;
          if (_cursor.moveToFirst()) {
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpName;
            _tmpName = _cursor.getString(_cursorIndexOfName);
            final String _tmpIcon;
            if (_cursor.isNull(_cursorIndexOfIcon)) {
              _tmpIcon = null;
            } else {
              _tmpIcon = _cursor.getString(_cursorIndexOfIcon);
            }
            final String _tmpColor;
            if (_cursor.isNull(_cursorIndexOfColor)) {
              _tmpColor = null;
            } else {
              _tmpColor = _cursor.getString(_cursorIndexOfColor);
            }
            final String _tmpOrigin;
            _tmpOrigin = _cursor.getString(_cursorIndexOfOrigin);
            final int _tmpSortIndex;
            _tmpSortIndex = _cursor.getInt(_cursorIndexOfSortIndex);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final String _tmpDescription;
            if (_cursor.isNull(_cursorIndexOfDescription)) {
              _tmpDescription = null;
            } else {
              _tmpDescription = _cursor.getString(_cursorIndexOfDescription);
            }
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            _result = new FolderEntity(_tmpId,_tmpName,_tmpIcon,_tmpColor,_tmpOrigin,_tmpSortIndex,_tmpPinnedAt,_tmpDescription,_tmpCreatedAt,_tmpUpdatedAt);
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object sessionIdsInFolder(final String folderId,
      final Continuation<? super List<String>> $completion) {
    final String _sql = "SELECT id FROM sessions WHERE folder_id = ? ORDER BY updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, folderId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<String>>() {
      @Override
      @NonNull
      public List<String> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final List<String> _result = new ArrayList<String>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final String _item;
            _item = _cursor.getString(0);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object titledFolderMembers(
      final Continuation<? super List<FolderMemberTitle>> $completion) {
    final String _sql = "SELECT folder_id AS folderId, title, updated_at AS updatedAt FROM sessions WHERE folder_id IS NOT NULL AND folder_id != '' AND title IS NOT NULL AND TRIM(title) != '' AND (parent_session_id IS NULL OR parent_session_id = '') ORDER BY folder_id, updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<FolderMemberTitle>>() {
      @Override
      @NonNull
      public List<FolderMemberTitle> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfFolderId = 0;
          final int _cursorIndexOfTitle = 1;
          final int _cursorIndexOfUpdatedAt = 2;
          final List<FolderMemberTitle> _result = new ArrayList<FolderMemberTitle>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final FolderMemberTitle _item;
            final String _tmpFolderId;
            _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            final String _tmpTitle;
            _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            _item = new FolderMemberTitle(_tmpFolderId,_tmpTitle,_tmpUpdatedAt);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object sessionCountInFolder(final String folderId,
      final Continuation<? super Integer> $completion) {
    final String _sql = "SELECT COUNT(*) FROM sessions WHERE folder_id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, folderId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Integer _result;
          if (_cursor.moveToFirst()) {
            final int _tmp;
            _tmp = _cursor.getInt(0);
            _result = _tmp;
          } else {
            _result = 0;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object loadMessages(final String sessionId,
      final Continuation<? super List<MessageEntity>> $completion) {
    final String _sql = "SELECT * FROM messages WHERE session_id = ? ORDER BY sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<MessageEntity>>() {
      @Override
      @NonNull
      public List<MessageEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfRole = CursorUtil.getColumnIndexOrThrow(_cursor, "role");
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndexOrThrow(_cursor, "parts_json");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfTokenUsage = CursorUtil.getColumnIndexOrThrow(_cursor, "token_usage");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfReasoningContent = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_content");
          final int _cursorIndexOfStreamInterruptCount = CursorUtil.getColumnIndexOrThrow(_cursor, "stream_interrupt_count");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfErrorInfo = CursorUtil.getColumnIndexOrThrow(_cursor, "error_info");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfModelDisplayName = CursorUtil.getColumnIndexOrThrow(_cursor, "model_display_name");
          final int _cursorIndexOfProviderType = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_type");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final List<MessageEntity> _result = new ArrayList<MessageEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final MessageEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpTokenUsage;
            if (_cursor.isNull(_cursorIndexOfTokenUsage)) {
              _tmpTokenUsage = null;
            } else {
              _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final String _tmpReasoningContent;
            if (_cursor.isNull(_cursorIndexOfReasoningContent)) {
              _tmpReasoningContent = null;
            } else {
              _tmpReasoningContent = _cursor.getString(_cursorIndexOfReasoningContent);
            }
            final int _tmpStreamInterruptCount;
            _tmpStreamInterruptCount = _cursor.getInt(_cursorIndexOfStreamInterruptCount);
            final Long _tmpUpdatedAt;
            if (_cursor.isNull(_cursorIndexOfUpdatedAt)) {
              _tmpUpdatedAt = null;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final String _tmpErrorInfo;
            if (_cursor.isNull(_cursorIndexOfErrorInfo)) {
              _tmpErrorInfo = null;
            } else {
              _tmpErrorInfo = _cursor.getString(_cursorIndexOfErrorInfo);
            }
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final String _tmpProviderInstanceId;
            if (_cursor.isNull(_cursorIndexOfProviderInstanceId)) {
              _tmpProviderInstanceId = null;
            } else {
              _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            }
            _item = new MessageEntity(_tmpId,_tmpSessionId,_tmpRole,_tmpPartsJson,_tmpCreatedAt,_tmpTokenUsage,_tmpSortOrder,_tmpReasoningContent,_tmpStreamInterruptCount,_tmpUpdatedAt,_tmpErrorInfo,_tmpModelId,_tmpModelDisplayName,_tmpProviderType,_tmpProviderInstanceId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Flow<List<MessageEntity>> observeMessages(final String sessionId) {
    final String _sql = "SELECT * FROM messages WHERE session_id = ? ORDER BY sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    return CoroutinesRoom.createFlow(__db, false, new String[] {"messages"}, new Callable<List<MessageEntity>>() {
      @Override
      @NonNull
      public List<MessageEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfRole = CursorUtil.getColumnIndexOrThrow(_cursor, "role");
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndexOrThrow(_cursor, "parts_json");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfTokenUsage = CursorUtil.getColumnIndexOrThrow(_cursor, "token_usage");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfReasoningContent = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_content");
          final int _cursorIndexOfStreamInterruptCount = CursorUtil.getColumnIndexOrThrow(_cursor, "stream_interrupt_count");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfErrorInfo = CursorUtil.getColumnIndexOrThrow(_cursor, "error_info");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfModelDisplayName = CursorUtil.getColumnIndexOrThrow(_cursor, "model_display_name");
          final int _cursorIndexOfProviderType = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_type");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final List<MessageEntity> _result = new ArrayList<MessageEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final MessageEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpTokenUsage;
            if (_cursor.isNull(_cursorIndexOfTokenUsage)) {
              _tmpTokenUsage = null;
            } else {
              _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final String _tmpReasoningContent;
            if (_cursor.isNull(_cursorIndexOfReasoningContent)) {
              _tmpReasoningContent = null;
            } else {
              _tmpReasoningContent = _cursor.getString(_cursorIndexOfReasoningContent);
            }
            final int _tmpStreamInterruptCount;
            _tmpStreamInterruptCount = _cursor.getInt(_cursorIndexOfStreamInterruptCount);
            final Long _tmpUpdatedAt;
            if (_cursor.isNull(_cursorIndexOfUpdatedAt)) {
              _tmpUpdatedAt = null;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final String _tmpErrorInfo;
            if (_cursor.isNull(_cursorIndexOfErrorInfo)) {
              _tmpErrorInfo = null;
            } else {
              _tmpErrorInfo = _cursor.getString(_cursorIndexOfErrorInfo);
            }
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final String _tmpProviderInstanceId;
            if (_cursor.isNull(_cursorIndexOfProviderInstanceId)) {
              _tmpProviderInstanceId = null;
            } else {
              _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            }
            _item = new MessageEntity(_tmpId,_tmpSessionId,_tmpRole,_tmpPartsJson,_tmpCreatedAt,_tmpTokenUsage,_tmpSortOrder,_tmpReasoningContent,_tmpStreamInterruptCount,_tmpUpdatedAt,_tmpErrorInfo,_tmpModelId,_tmpModelDisplayName,_tmpProviderType,_tmpProviderInstanceId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }

      @Override
      protected void finalize() {
        _statement.release();
      }
    });
  }

  @Override
  public Object earliestCreatedAt(final List<String> ids,
      final Continuation<? super Long> $completion) {
    final StringBuilder _stringBuilder = StringUtil.newStringBuilder();
    _stringBuilder.append("SELECT MIN(created_at) FROM messages WHERE id IN (");
    final int _inputSize = ids.size();
    StringUtil.appendPlaceholders(_stringBuilder, _inputSize);
    _stringBuilder.append(")");
    final String _sql = _stringBuilder.toString();
    final int _argCount = 0 + _inputSize;
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, _argCount);
    int _argIndex = 1;
    for (String _item : ids) {
      _statement.bindString(_argIndex, _item);
      _argIndex++;
    }
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Long>() {
      @Override
      @Nullable
      public Long call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Long _result;
          if (_cursor.moveToFirst()) {
            final Long _tmp;
            if (_cursor.isNull(0)) {
              _tmp = null;
            } else {
              _tmp = _cursor.getLong(0);
            }
            _result = _tmp;
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object loadUserMessagesSince(final long since, final int limit,
      final Continuation<? super List<MessageEntity>> $completion) {
    final String _sql = "SELECT * FROM messages WHERE role = 'user' AND created_at > ? ORDER BY created_at ASC LIMIT ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 2);
    int _argIndex = 1;
    _statement.bindLong(_argIndex, since);
    _argIndex = 2;
    _statement.bindLong(_argIndex, limit);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<MessageEntity>>() {
      @Override
      @NonNull
      public List<MessageEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfRole = CursorUtil.getColumnIndexOrThrow(_cursor, "role");
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndexOrThrow(_cursor, "parts_json");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfTokenUsage = CursorUtil.getColumnIndexOrThrow(_cursor, "token_usage");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfReasoningContent = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_content");
          final int _cursorIndexOfStreamInterruptCount = CursorUtil.getColumnIndexOrThrow(_cursor, "stream_interrupt_count");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfErrorInfo = CursorUtil.getColumnIndexOrThrow(_cursor, "error_info");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfModelDisplayName = CursorUtil.getColumnIndexOrThrow(_cursor, "model_display_name");
          final int _cursorIndexOfProviderType = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_type");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final List<MessageEntity> _result = new ArrayList<MessageEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final MessageEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpTokenUsage;
            if (_cursor.isNull(_cursorIndexOfTokenUsage)) {
              _tmpTokenUsage = null;
            } else {
              _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final String _tmpReasoningContent;
            if (_cursor.isNull(_cursorIndexOfReasoningContent)) {
              _tmpReasoningContent = null;
            } else {
              _tmpReasoningContent = _cursor.getString(_cursorIndexOfReasoningContent);
            }
            final int _tmpStreamInterruptCount;
            _tmpStreamInterruptCount = _cursor.getInt(_cursorIndexOfStreamInterruptCount);
            final Long _tmpUpdatedAt;
            if (_cursor.isNull(_cursorIndexOfUpdatedAt)) {
              _tmpUpdatedAt = null;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final String _tmpErrorInfo;
            if (_cursor.isNull(_cursorIndexOfErrorInfo)) {
              _tmpErrorInfo = null;
            } else {
              _tmpErrorInfo = _cursor.getString(_cursorIndexOfErrorInfo);
            }
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final String _tmpProviderInstanceId;
            if (_cursor.isNull(_cursorIndexOfProviderInstanceId)) {
              _tmpProviderInstanceId = null;
            } else {
              _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            }
            _item = new MessageEntity(_tmpId,_tmpSessionId,_tmpRole,_tmpPartsJson,_tmpCreatedAt,_tmpTokenUsage,_tmpSortOrder,_tmpReasoningContent,_tmpStreamInterruptCount,_tmpUpdatedAt,_tmpErrorInfo,_tmpModelId,_tmpModelDisplayName,_tmpProviderType,_tmpProviderInstanceId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object nextSortOrder(final String sessionId,
      final Continuation<? super Integer> $completion) {
    final String _sql = "SELECT COALESCE(MAX(sort_order), -1) + 1 FROM messages WHERE session_id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Integer _result;
          if (_cursor.moveToFirst()) {
            final int _tmp;
            _tmp = _cursor.getInt(0);
            _result = _tmp;
          } else {
            _result = 0;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object totalMessageCount(final Continuation<? super Integer> $completion) {
    final String _sql = "SELECT COUNT(*) FROM messages";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Integer _result;
          if (_cursor.moveToFirst()) {
            final int _tmp;
            _tmp = _cursor.getInt(0);
            _result = _tmp;
          } else {
            _result = 0;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object tokenUsages(final String sessionId,
      final Continuation<? super List<String>> $completion) {
    final String _sql = "SELECT token_usage FROM messages WHERE session_id = ? AND token_usage IS NOT NULL ORDER BY sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<String>>() {
      @Override
      @NonNull
      public List<String> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final List<String> _result = new ArrayList<String>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final String _item;
            _item = _cursor.getString(0);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object allUsageRecords(final Continuation<? super List<UsageRecord>> $completion) {
    final String _sql = "\n"
            + "        SELECT COALESCE(m.model_id, s.model_id) AS modelId,\n"
            + "               m.model_display_name  AS modelDisplayName,\n"
            + "               m.provider_type       AS providerType,\n"
            + "               (m.model_id IS NOT NULL) AS hasSnapshot,\n"
            + "               m.token_usage AS tokenUsage, m.created_at AS createdAt, m.session_id AS sessionId\n"
            + "        FROM messages m LEFT JOIN sessions s ON m.session_id = s.id\n"
            + "        WHERE m.token_usage IS NOT NULL\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<UsageRecord>>() {
      @Override
      @NonNull
      public List<UsageRecord> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfModelId = 0;
          final int _cursorIndexOfModelDisplayName = 1;
          final int _cursorIndexOfProviderType = 2;
          final int _cursorIndexOfHasSnapshot = 3;
          final int _cursorIndexOfTokenUsage = 4;
          final int _cursorIndexOfCreatedAt = 5;
          final int _cursorIndexOfSessionId = 6;
          final List<UsageRecord> _result = new ArrayList<UsageRecord>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final UsageRecord _item;
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final boolean _tmpHasSnapshot;
            final int _tmp;
            _tmp = _cursor.getInt(_cursorIndexOfHasSnapshot);
            _tmpHasSnapshot = _tmp != 0;
            final String _tmpTokenUsage;
            _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            _item = new UsageRecord(_tmpModelId,_tmpModelDisplayName,_tmpProviderType,_tmpHasSnapshot,_tmpTokenUsage,_tmpCreatedAt,_tmpSessionId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object usageRowsSince(final long sinceMs,
      final Continuation<? super List<UsageRowRecord>> $completion) {
    final String _sql = "\n"
            + "        SELECT m.created_at AS createdAt, m.session_id AS sessionId,\n"
            + "               m.model_id AS modelId, s.model_id AS sessionModelId,\n"
            + "               m.model_display_name AS modelDisplayName, m.provider_type AS providerType,\n"
            + "               m.provider_instance_id AS providerInstanceId, m.token_usage AS tokenUsage\n"
            + "        FROM messages m LEFT JOIN sessions s ON m.session_id = s.id\n"
            + "        WHERE m.token_usage IS NOT NULL AND m.created_at >= ?\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindLong(_argIndex, sinceMs);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<UsageRowRecord>>() {
      @Override
      @NonNull
      public List<UsageRowRecord> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfCreatedAt = 0;
          final int _cursorIndexOfSessionId = 1;
          final int _cursorIndexOfModelId = 2;
          final int _cursorIndexOfSessionModelId = 3;
          final int _cursorIndexOfModelDisplayName = 4;
          final int _cursorIndexOfProviderType = 5;
          final int _cursorIndexOfProviderInstanceId = 6;
          final int _cursorIndexOfTokenUsage = 7;
          final List<UsageRowRecord> _result = new ArrayList<UsageRowRecord>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final UsageRowRecord _item;
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpSessionModelId;
            if (_cursor.isNull(_cursorIndexOfSessionModelId)) {
              _tmpSessionModelId = null;
            } else {
              _tmpSessionModelId = _cursor.getString(_cursorIndexOfSessionModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final String _tmpProviderInstanceId;
            if (_cursor.isNull(_cursorIndexOfProviderInstanceId)) {
              _tmpProviderInstanceId = null;
            } else {
              _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            }
            final String _tmpTokenUsage;
            if (_cursor.isNull(_cursorIndexOfTokenUsage)) {
              _tmpTokenUsage = null;
            } else {
              _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            }
            _item = new UsageRowRecord(_tmpCreatedAt,_tmpSessionId,_tmpModelId,_tmpSessionModelId,_tmpModelDisplayName,_tmpProviderType,_tmpProviderInstanceId,_tmpTokenUsage);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object lastMessageParts(final String sessionId,
      final Continuation<? super String> $completion) {
    final String _sql = "\n"
            + "        SELECT parts_json FROM messages\n"
            + "        WHERE session_id = ?\n"
            + "        ORDER BY sort_order DESC LIMIT 1\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<String>() {
      @Override
      @Nullable
      public String call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final String _result;
          if (_cursor.moveToFirst()) {
            if (_cursor.isNull(0)) {
              _result = null;
            } else {
              _result = _cursor.getString(0);
            }
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object lastMessageTailPerSession(
      final Continuation<? super List<SessionTailRow>> $completion) {
    final String _sql = "\n"
            + "        SELECT m.session_id AS session_id, m.role AS role, m.parts_json AS parts_json\n"
            + "        FROM messages m\n"
            + "        WHERE m.sort_order = (\n"
            + "            SELECT MAX(m2.sort_order) FROM messages m2 WHERE m2.session_id = m.session_id\n"
            + "        )\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<SessionTailRow>>() {
      @Override
      @NonNull
      public List<SessionTailRow> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfSessionId = 0;
          final int _cursorIndexOfRole = 1;
          final int _cursorIndexOfPartsJson = 2;
          final List<SessionTailRow> _result = new ArrayList<SessionTailRow>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final SessionTailRow _item;
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            _item = new SessionTailRow(_tmpSessionId,_tmpRole,_tmpPartsJson);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object messageHeadNewestFirst(final String sessionId, final int offset,
      final Continuation<? super MessageHeadRow> $completion) {
    final String _sql = "\n"
            + "        SELECT id, role, parts_json FROM messages\n"
            + "        WHERE session_id = ?\n"
            + "        ORDER BY sort_order DESC LIMIT 1 OFFSET ?\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 2);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    _argIndex = 2;
    _statement.bindLong(_argIndex, offset);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<MessageHeadRow>() {
      @Override
      @Nullable
      public MessageHeadRow call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = 0;
          final int _cursorIndexOfRole = 1;
          final int _cursorIndexOfPartsJson = 2;
          final MessageHeadRow _result;
          if (_cursor.moveToFirst()) {
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            _result = new MessageHeadRow(_tmpId,_tmpRole,_tmpPartsJson);
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Flow<List<ChatSessionEntity>> observeSessionsSorted() {
    final String _sql = "SELECT * FROM sessions ORDER BY CASE WHEN pinned_at IS NOT NULL THEN 0 ELSE 1 END, pinned_at DESC, updated_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    return CoroutinesRoom.createFlow(__db, false, new String[] {"sessions"}, new Callable<List<ChatSessionEntity>>() {
      @Override
      @NonNull
      public List<ChatSessionEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndexOrThrow(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndexOrThrow(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndexOrThrow(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndexOrThrow(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndexOrThrow(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndexOrThrow(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndexOrThrow(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndexOrThrow(_cursor, "parent_tool_use_id");
          final List<ChatSessionEntity> _result = new ArrayList<ChatSessionEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ChatSessionEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpTitle;
            if (_cursor.isNull(_cursorIndexOfTitle)) {
              _tmpTitle = null;
            } else {
              _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            }
            final String _tmpModelId;
            _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final long _tmpUpdatedAt;
            _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            final String _tmpCategory;
            if (_cursor.isNull(_cursorIndexOfCategory)) {
              _tmpCategory = null;
            } else {
              _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
            }
            final String _tmpLastMessage;
            if (_cursor.isNull(_cursorIndexOfLastMessage)) {
              _tmpLastMessage = null;
            } else {
              _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
            }
            final String _tmpModelBinding;
            if (_cursor.isNull(_cursorIndexOfModelBinding)) {
              _tmpModelBinding = null;
            } else {
              _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
            }
            final String _tmpSource;
            if (_cursor.isNull(_cursorIndexOfSource)) {
              _tmpSource = null;
            } else {
              _tmpSource = _cursor.getString(_cursorIndexOfSource);
            }
            final int _tmpMemoryEnabled;
            _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            final Long _tmpPinnedAt;
            if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
              _tmpPinnedAt = null;
            } else {
              _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
            }
            final int _tmpEditCount;
            _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            final String _tmpThinkingOverride;
            if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
              _tmpThinkingOverride = null;
            } else {
              _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
            }
            final String _tmpFolderId;
            if (_cursor.isNull(_cursorIndexOfFolderId)) {
              _tmpFolderId = null;
            } else {
              _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
            }
            final String _tmpParentSessionId;
            if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
              _tmpParentSessionId = null;
            } else {
              _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
            }
            final String _tmpParentToolUseId;
            if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
              _tmpParentToolUseId = null;
            } else {
              _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
            }
            _item = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }

      @Override
      protected void finalize() {
        _statement.release();
      }
    });
  }

  @Override
  public Object latestCompactMarker(final String sessionId,
      final Continuation<? super CompactMarkerEntity> $completion) {
    final String _sql = "SELECT * FROM compact_markers WHERE session_id = ? ORDER BY created_at DESC LIMIT 1";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<CompactMarkerEntity>() {
      @Override
      @Nullable
      public CompactMarkerEntity call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfSummary = CursorUtil.getColumnIndexOrThrow(_cursor, "summary");
          final int _cursorIndexOfFirstKeptSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "first_kept_sort_order");
          final int _cursorIndexOfCompactedCount = CursorUtil.getColumnIndexOrThrow(_cursor, "compacted_count");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUiBoundarySortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "ui_boundary_sort_order");
          final int _cursorIndexOfBoundaryMessageId = CursorUtil.getColumnIndexOrThrow(_cursor, "boundary_message_id");
          final int _cursorIndexOfFirstKeptMessageId = CursorUtil.getColumnIndexOrThrow(_cursor, "first_kept_message_id");
          final int _cursorIndexOfLastCompactedMessageId = CursorUtil.getColumnIndexOrThrow(_cursor, "last_compacted_message_id");
          final int _cursorIndexOfVersion = CursorUtil.getColumnIndexOrThrow(_cursor, "version");
          final CompactMarkerEntity _result;
          if (_cursor.moveToFirst()) {
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpSummary;
            _tmpSummary = _cursor.getString(_cursorIndexOfSummary);
            final int _tmpFirstKeptSortOrder;
            _tmpFirstKeptSortOrder = _cursor.getInt(_cursorIndexOfFirstKeptSortOrder);
            final int _tmpCompactedCount;
            _tmpCompactedCount = _cursor.getInt(_cursorIndexOfCompactedCount);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final Integer _tmpUiBoundarySortOrder;
            if (_cursor.isNull(_cursorIndexOfUiBoundarySortOrder)) {
              _tmpUiBoundarySortOrder = null;
            } else {
              _tmpUiBoundarySortOrder = _cursor.getInt(_cursorIndexOfUiBoundarySortOrder);
            }
            final String _tmpBoundaryMessageId;
            if (_cursor.isNull(_cursorIndexOfBoundaryMessageId)) {
              _tmpBoundaryMessageId = null;
            } else {
              _tmpBoundaryMessageId = _cursor.getString(_cursorIndexOfBoundaryMessageId);
            }
            final String _tmpFirstKeptMessageId;
            if (_cursor.isNull(_cursorIndexOfFirstKeptMessageId)) {
              _tmpFirstKeptMessageId = null;
            } else {
              _tmpFirstKeptMessageId = _cursor.getString(_cursorIndexOfFirstKeptMessageId);
            }
            final String _tmpLastCompactedMessageId;
            if (_cursor.isNull(_cursorIndexOfLastCompactedMessageId)) {
              _tmpLastCompactedMessageId = null;
            } else {
              _tmpLastCompactedMessageId = _cursor.getString(_cursorIndexOfLastCompactedMessageId);
            }
            final int _tmpVersion;
            _tmpVersion = _cursor.getInt(_cursorIndexOfVersion);
            _result = new CompactMarkerEntity(_tmpId,_tmpSessionId,_tmpSummary,_tmpFirstKeptSortOrder,_tmpCompactedCount,_tmpCreatedAt,_tmpUiBoundarySortOrder,_tmpBoundaryMessageId,_tmpFirstKeptMessageId,_tmpLastCompactedMessageId,_tmpVersion);
          } else {
            _result = null;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object listCompactMarkers(final String sessionId,
      final Continuation<? super List<CompactMarkerEntity>> $completion) {
    final String _sql = "SELECT * FROM compact_markers WHERE session_id = ? ORDER BY created_at ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<CompactMarkerEntity>>() {
      @Override
      @NonNull
      public List<CompactMarkerEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfSummary = CursorUtil.getColumnIndexOrThrow(_cursor, "summary");
          final int _cursorIndexOfFirstKeptSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "first_kept_sort_order");
          final int _cursorIndexOfCompactedCount = CursorUtil.getColumnIndexOrThrow(_cursor, "compacted_count");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfUiBoundarySortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "ui_boundary_sort_order");
          final int _cursorIndexOfBoundaryMessageId = CursorUtil.getColumnIndexOrThrow(_cursor, "boundary_message_id");
          final int _cursorIndexOfFirstKeptMessageId = CursorUtil.getColumnIndexOrThrow(_cursor, "first_kept_message_id");
          final int _cursorIndexOfLastCompactedMessageId = CursorUtil.getColumnIndexOrThrow(_cursor, "last_compacted_message_id");
          final int _cursorIndexOfVersion = CursorUtil.getColumnIndexOrThrow(_cursor, "version");
          final List<CompactMarkerEntity> _result = new ArrayList<CompactMarkerEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final CompactMarkerEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpSummary;
            _tmpSummary = _cursor.getString(_cursorIndexOfSummary);
            final int _tmpFirstKeptSortOrder;
            _tmpFirstKeptSortOrder = _cursor.getInt(_cursorIndexOfFirstKeptSortOrder);
            final int _tmpCompactedCount;
            _tmpCompactedCount = _cursor.getInt(_cursorIndexOfCompactedCount);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final Integer _tmpUiBoundarySortOrder;
            if (_cursor.isNull(_cursorIndexOfUiBoundarySortOrder)) {
              _tmpUiBoundarySortOrder = null;
            } else {
              _tmpUiBoundarySortOrder = _cursor.getInt(_cursorIndexOfUiBoundarySortOrder);
            }
            final String _tmpBoundaryMessageId;
            if (_cursor.isNull(_cursorIndexOfBoundaryMessageId)) {
              _tmpBoundaryMessageId = null;
            } else {
              _tmpBoundaryMessageId = _cursor.getString(_cursorIndexOfBoundaryMessageId);
            }
            final String _tmpFirstKeptMessageId;
            if (_cursor.isNull(_cursorIndexOfFirstKeptMessageId)) {
              _tmpFirstKeptMessageId = null;
            } else {
              _tmpFirstKeptMessageId = _cursor.getString(_cursorIndexOfFirstKeptMessageId);
            }
            final String _tmpLastCompactedMessageId;
            if (_cursor.isNull(_cursorIndexOfLastCompactedMessageId)) {
              _tmpLastCompactedMessageId = null;
            } else {
              _tmpLastCompactedMessageId = _cursor.getString(_cursorIndexOfLastCompactedMessageId);
            }
            final int _tmpVersion;
            _tmpVersion = _cursor.getInt(_cursorIndexOfVersion);
            _item = new CompactMarkerEntity(_tmpId,_tmpSessionId,_tmpSummary,_tmpFirstKeptSortOrder,_tmpCompactedCount,_tmpCreatedAt,_tmpUiBoundarySortOrder,_tmpBoundaryMessageId,_tmpFirstKeptMessageId,_tmpLastCompactedMessageId,_tmpVersion);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object loadMessagesPage(final String sessionId, final int offset, final int limit,
      final Continuation<? super List<MessageEntity>> $completion) {
    final String _sql = "\n"
            + "        SELECT * FROM messages\n"
            + "        WHERE session_id = ?\n"
            + "        ORDER BY sort_order ASC, created_at ASC\n"
            + "        LIMIT ? OFFSET ?\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 3);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    _argIndex = 2;
    _statement.bindLong(_argIndex, limit);
    _argIndex = 3;
    _statement.bindLong(_argIndex, offset);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<MessageEntity>>() {
      @Override
      @NonNull
      public List<MessageEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfRole = CursorUtil.getColumnIndexOrThrow(_cursor, "role");
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndexOrThrow(_cursor, "parts_json");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfTokenUsage = CursorUtil.getColumnIndexOrThrow(_cursor, "token_usage");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfReasoningContent = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_content");
          final int _cursorIndexOfStreamInterruptCount = CursorUtil.getColumnIndexOrThrow(_cursor, "stream_interrupt_count");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfErrorInfo = CursorUtil.getColumnIndexOrThrow(_cursor, "error_info");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfModelDisplayName = CursorUtil.getColumnIndexOrThrow(_cursor, "model_display_name");
          final int _cursorIndexOfProviderType = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_type");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final List<MessageEntity> _result = new ArrayList<MessageEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final MessageEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpTokenUsage;
            if (_cursor.isNull(_cursorIndexOfTokenUsage)) {
              _tmpTokenUsage = null;
            } else {
              _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final String _tmpReasoningContent;
            if (_cursor.isNull(_cursorIndexOfReasoningContent)) {
              _tmpReasoningContent = null;
            } else {
              _tmpReasoningContent = _cursor.getString(_cursorIndexOfReasoningContent);
            }
            final int _tmpStreamInterruptCount;
            _tmpStreamInterruptCount = _cursor.getInt(_cursorIndexOfStreamInterruptCount);
            final Long _tmpUpdatedAt;
            if (_cursor.isNull(_cursorIndexOfUpdatedAt)) {
              _tmpUpdatedAt = null;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final String _tmpErrorInfo;
            if (_cursor.isNull(_cursorIndexOfErrorInfo)) {
              _tmpErrorInfo = null;
            } else {
              _tmpErrorInfo = _cursor.getString(_cursorIndexOfErrorInfo);
            }
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final String _tmpProviderInstanceId;
            if (_cursor.isNull(_cursorIndexOfProviderInstanceId)) {
              _tmpProviderInstanceId = null;
            } else {
              _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            }
            _item = new MessageEntity(_tmpId,_tmpSessionId,_tmpRole,_tmpPartsJson,_tmpCreatedAt,_tmpTokenUsage,_tmpSortOrder,_tmpReasoningContent,_tmpStreamInterruptCount,_tmpUpdatedAt,_tmpErrorInfo,_tmpModelId,_tmpModelDisplayName,_tmpProviderType,_tmpProviderInstanceId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object loadMessagesPageInRange(final String sessionId, final int offset, final int limit,
      final Long startMs, final Long endMs,
      final Continuation<? super List<MessageEntity>> $completion) {
    final String _sql = "\n"
            + "        SELECT * FROM messages\n"
            + "        WHERE session_id = ?\n"
            + "          AND (? IS NULL OR created_at >= ?)\n"
            + "          AND (? IS NULL OR created_at <= ?)\n"
            + "        ORDER BY sort_order ASC, created_at ASC\n"
            + "        LIMIT ? OFFSET ?\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 7);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    _argIndex = 2;
    if (startMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, startMs);
    }
    _argIndex = 3;
    if (startMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, startMs);
    }
    _argIndex = 4;
    if (endMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, endMs);
    }
    _argIndex = 5;
    if (endMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, endMs);
    }
    _argIndex = 6;
    _statement.bindLong(_argIndex, limit);
    _argIndex = 7;
    _statement.bindLong(_argIndex, offset);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<MessageEntity>>() {
      @Override
      @NonNull
      public List<MessageEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "session_id");
          final int _cursorIndexOfRole = CursorUtil.getColumnIndexOrThrow(_cursor, "role");
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndexOrThrow(_cursor, "parts_json");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfTokenUsage = CursorUtil.getColumnIndexOrThrow(_cursor, "token_usage");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfReasoningContent = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_content");
          final int _cursorIndexOfStreamInterruptCount = CursorUtil.getColumnIndexOrThrow(_cursor, "stream_interrupt_count");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "updated_at");
          final int _cursorIndexOfErrorInfo = CursorUtil.getColumnIndexOrThrow(_cursor, "error_info");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndexOrThrow(_cursor, "model_id");
          final int _cursorIndexOfModelDisplayName = CursorUtil.getColumnIndexOrThrow(_cursor, "model_display_name");
          final int _cursorIndexOfProviderType = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_type");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final List<MessageEntity> _result = new ArrayList<MessageEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final MessageEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpSessionId;
            _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            final String _tmpRole;
            _tmpRole = _cursor.getString(_cursorIndexOfRole);
            final String _tmpPartsJson;
            _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpTokenUsage;
            if (_cursor.isNull(_cursorIndexOfTokenUsage)) {
              _tmpTokenUsage = null;
            } else {
              _tmpTokenUsage = _cursor.getString(_cursorIndexOfTokenUsage);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final String _tmpReasoningContent;
            if (_cursor.isNull(_cursorIndexOfReasoningContent)) {
              _tmpReasoningContent = null;
            } else {
              _tmpReasoningContent = _cursor.getString(_cursorIndexOfReasoningContent);
            }
            final int _tmpStreamInterruptCount;
            _tmpStreamInterruptCount = _cursor.getInt(_cursorIndexOfStreamInterruptCount);
            final Long _tmpUpdatedAt;
            if (_cursor.isNull(_cursorIndexOfUpdatedAt)) {
              _tmpUpdatedAt = null;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final String _tmpErrorInfo;
            if (_cursor.isNull(_cursorIndexOfErrorInfo)) {
              _tmpErrorInfo = null;
            } else {
              _tmpErrorInfo = _cursor.getString(_cursorIndexOfErrorInfo);
            }
            final String _tmpModelId;
            if (_cursor.isNull(_cursorIndexOfModelId)) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final String _tmpModelDisplayName;
            if (_cursor.isNull(_cursorIndexOfModelDisplayName)) {
              _tmpModelDisplayName = null;
            } else {
              _tmpModelDisplayName = _cursor.getString(_cursorIndexOfModelDisplayName);
            }
            final String _tmpProviderType;
            if (_cursor.isNull(_cursorIndexOfProviderType)) {
              _tmpProviderType = null;
            } else {
              _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            }
            final String _tmpProviderInstanceId;
            if (_cursor.isNull(_cursorIndexOfProviderInstanceId)) {
              _tmpProviderInstanceId = null;
            } else {
              _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            }
            _item = new MessageEntity(_tmpId,_tmpSessionId,_tmpRole,_tmpPartsJson,_tmpCreatedAt,_tmpTokenUsage,_tmpSortOrder,_tmpReasoningContent,_tmpStreamInterruptCount,_tmpUpdatedAt,_tmpErrorInfo,_tmpModelId,_tmpModelDisplayName,_tmpProviderType,_tmpProviderInstanceId);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object messageCountForSession(final String sessionId,
      final Continuation<? super Integer> $completion) {
    final String _sql = "SELECT COUNT(*) FROM messages WHERE session_id = ?";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Integer _result;
          if (_cursor.moveToFirst()) {
            final int _tmp;
            _tmp = _cursor.getInt(0);
            _result = _tmp;
          } else {
            _result = 0;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object messageCountForSessionInRange(final String sessionId, final Long startMs,
      final Long endMs, final Continuation<? super Integer> $completion) {
    final String _sql = "\n"
            + "        SELECT COUNT(*) FROM messages\n"
            + "        WHERE session_id = ?\n"
            + "          AND (? IS NULL OR created_at >= ?)\n"
            + "          AND (? IS NULL OR created_at <= ?)\n"
            + "    ";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 5);
    int _argIndex = 1;
    _statement.bindString(_argIndex, sessionId);
    _argIndex = 2;
    if (startMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, startMs);
    }
    _argIndex = 3;
    if (startMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, startMs);
    }
    _argIndex = 4;
    if (endMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, endMs);
    }
    _argIndex = 5;
    if (endMs == null) {
      _statement.bindNull(_argIndex);
    } else {
      _statement.bindLong(_argIndex, endMs);
    }
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<Integer>() {
      @Override
      @NonNull
      public Integer call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final Integer _result;
          if (_cursor.moveToFirst()) {
            final int _tmp;
            _tmp = _cursor.getInt(0);
            _result = _tmp;
          } else {
            _result = 0;
          }
          return _result;
        } finally {
          _cursor.close();
          _statement.release();
        }
      }
    }, $completion);
  }

  @Override
  public Object runSessionSearchQuery(final SupportSQLiteQuery query,
      final Continuation<? super List<SessionSearchRow>> $completion) {
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<SessionSearchRow>>() {
      @Override
      @NonNull
      public List<SessionSearchRow> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, query, false, null);
        try {
          final int _cursorIndexOfHitPartsJson = CursorUtil.getColumnIndex(_cursor, "hit_parts_json");
          final int _cursorIndexOfId = CursorUtil.getColumnIndex(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndex(_cursor, "title");
          final int _cursorIndexOfModelId = CursorUtil.getColumnIndex(_cursor, "model_id");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndex(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndex(_cursor, "updated_at");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndex(_cursor, "category");
          final int _cursorIndexOfLastMessage = CursorUtil.getColumnIndex(_cursor, "last_message");
          final int _cursorIndexOfModelBinding = CursorUtil.getColumnIndex(_cursor, "model_binding");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndex(_cursor, "source");
          final int _cursorIndexOfMemoryEnabled = CursorUtil.getColumnIndex(_cursor, "memory_enabled");
          final int _cursorIndexOfPinnedAt = CursorUtil.getColumnIndex(_cursor, "pinned_at");
          final int _cursorIndexOfEditCount = CursorUtil.getColumnIndex(_cursor, "edit_count");
          final int _cursorIndexOfThinkingOverride = CursorUtil.getColumnIndex(_cursor, "thinking_override");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndex(_cursor, "folder_id");
          final int _cursorIndexOfParentSessionId = CursorUtil.getColumnIndex(_cursor, "parent_session_id");
          final int _cursorIndexOfParentToolUseId = CursorUtil.getColumnIndex(_cursor, "parent_tool_use_id");
          final List<SessionSearchRow> _result = new ArrayList<SessionSearchRow>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final SessionSearchRow _item;
            final String _tmpHitPartsJson;
            if (_cursorIndexOfHitPartsJson == -1) {
              _tmpHitPartsJson = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfHitPartsJson)) {
                _tmpHitPartsJson = null;
              } else {
                _tmpHitPartsJson = _cursor.getString(_cursorIndexOfHitPartsJson);
              }
            }
            final ChatSessionEntity _tmpSession;
            final String _tmpId;
            if (_cursorIndexOfId == -1) {
              _tmpId = null;
            } else {
              _tmpId = _cursor.getString(_cursorIndexOfId);
            }
            final String _tmpTitle;
            if (_cursorIndexOfTitle == -1) {
              _tmpTitle = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfTitle)) {
                _tmpTitle = null;
              } else {
                _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
              }
            }
            final String _tmpModelId;
            if (_cursorIndexOfModelId == -1) {
              _tmpModelId = null;
            } else {
              _tmpModelId = _cursor.getString(_cursorIndexOfModelId);
            }
            final long _tmpCreatedAt;
            if (_cursorIndexOfCreatedAt == -1) {
              _tmpCreatedAt = 0;
            } else {
              _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            }
            final long _tmpUpdatedAt;
            if (_cursorIndexOfUpdatedAt == -1) {
              _tmpUpdatedAt = 0;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final String _tmpCategory;
            if (_cursorIndexOfCategory == -1) {
              _tmpCategory = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfCategory)) {
                _tmpCategory = null;
              } else {
                _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
              }
            }
            final String _tmpLastMessage;
            if (_cursorIndexOfLastMessage == -1) {
              _tmpLastMessage = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfLastMessage)) {
                _tmpLastMessage = null;
              } else {
                _tmpLastMessage = _cursor.getString(_cursorIndexOfLastMessage);
              }
            }
            final String _tmpModelBinding;
            if (_cursorIndexOfModelBinding == -1) {
              _tmpModelBinding = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfModelBinding)) {
                _tmpModelBinding = null;
              } else {
                _tmpModelBinding = _cursor.getString(_cursorIndexOfModelBinding);
              }
            }
            final String _tmpSource;
            if (_cursorIndexOfSource == -1) {
              _tmpSource = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfSource)) {
                _tmpSource = null;
              } else {
                _tmpSource = _cursor.getString(_cursorIndexOfSource);
              }
            }
            final int _tmpMemoryEnabled;
            if (_cursorIndexOfMemoryEnabled == -1) {
              _tmpMemoryEnabled = 0;
            } else {
              _tmpMemoryEnabled = _cursor.getInt(_cursorIndexOfMemoryEnabled);
            }
            final Long _tmpPinnedAt;
            if (_cursorIndexOfPinnedAt == -1) {
              _tmpPinnedAt = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfPinnedAt)) {
                _tmpPinnedAt = null;
              } else {
                _tmpPinnedAt = _cursor.getLong(_cursorIndexOfPinnedAt);
              }
            }
            final int _tmpEditCount;
            if (_cursorIndexOfEditCount == -1) {
              _tmpEditCount = 0;
            } else {
              _tmpEditCount = _cursor.getInt(_cursorIndexOfEditCount);
            }
            final String _tmpThinkingOverride;
            if (_cursorIndexOfThinkingOverride == -1) {
              _tmpThinkingOverride = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfThinkingOverride)) {
                _tmpThinkingOverride = null;
              } else {
                _tmpThinkingOverride = _cursor.getString(_cursorIndexOfThinkingOverride);
              }
            }
            final String _tmpFolderId;
            if (_cursorIndexOfFolderId == -1) {
              _tmpFolderId = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfFolderId)) {
                _tmpFolderId = null;
              } else {
                _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
              }
            }
            final String _tmpParentSessionId;
            if (_cursorIndexOfParentSessionId == -1) {
              _tmpParentSessionId = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfParentSessionId)) {
                _tmpParentSessionId = null;
              } else {
                _tmpParentSessionId = _cursor.getString(_cursorIndexOfParentSessionId);
              }
            }
            final String _tmpParentToolUseId;
            if (_cursorIndexOfParentToolUseId == -1) {
              _tmpParentToolUseId = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfParentToolUseId)) {
                _tmpParentToolUseId = null;
              } else {
                _tmpParentToolUseId = _cursor.getString(_cursorIndexOfParentToolUseId);
              }
            }
            _tmpSession = new ChatSessionEntity(_tmpId,_tmpTitle,_tmpModelId,_tmpCreatedAt,_tmpUpdatedAt,_tmpCategory,_tmpLastMessage,_tmpModelBinding,_tmpSource,_tmpMemoryEnabled,_tmpPinnedAt,_tmpEditCount,_tmpThinkingOverride,_tmpFolderId,_tmpParentSessionId,_tmpParentToolUseId);
            _item = new SessionSearchRow(_tmpSession,_tmpHitPartsJson);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }
    }, $completion);
  }

  @Override
  public Object runPartsJsonQuery(final SupportSQLiteQuery query,
      final Continuation<? super List<PartsJsonRow>> $completion) {
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<PartsJsonRow>>() {
      @Override
      @NonNull
      public List<PartsJsonRow> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, query, false, null);
        try {
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndex(_cursor, "parts_json");
          final List<PartsJsonRow> _result = new ArrayList<PartsJsonRow>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final PartsJsonRow _item;
            final String _tmpPartsJson;
            if (_cursorIndexOfPartsJson == -1) {
              _tmpPartsJson = null;
            } else {
              _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            }
            _item = new PartsJsonRow(_tmpPartsJson);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }
    }, $completion);
  }

  @Override
  public Object runSessionsMetaQuery(final SupportSQLiteQuery query,
      final Continuation<? super List<SessionMetaRow>> $completion) {
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<SessionMetaRow>>() {
      @Override
      @NonNull
      public List<SessionMetaRow> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, query, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndex(_cursor, "id");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndex(_cursor, "title");
          final int _cursorIndexOfFirstUserMsg = CursorUtil.getColumnIndex(_cursor, "first_user_msg");
          final int _cursorIndexOfSource = CursorUtil.getColumnIndex(_cursor, "source");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndex(_cursor, "created_at");
          final int _cursorIndexOfUpdatedAt = CursorUtil.getColumnIndex(_cursor, "updated_at");
          final int _cursorIndexOfMsgCount = CursorUtil.getColumnIndex(_cursor, "msg_count");
          final int _cursorIndexOfFolderId = CursorUtil.getColumnIndex(_cursor, "folder_id");
          final int _cursorIndexOfCategory = CursorUtil.getColumnIndex(_cursor, "category");
          final List<SessionMetaRow> _result = new ArrayList<SessionMetaRow>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final SessionMetaRow _item;
            final String _tmpId;
            if (_cursorIndexOfId == -1) {
              _tmpId = null;
            } else {
              _tmpId = _cursor.getString(_cursorIndexOfId);
            }
            final String _tmpTitle;
            if (_cursorIndexOfTitle == -1) {
              _tmpTitle = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfTitle)) {
                _tmpTitle = null;
              } else {
                _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
              }
            }
            final String _tmpFirstUserMsg;
            if (_cursorIndexOfFirstUserMsg == -1) {
              _tmpFirstUserMsg = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfFirstUserMsg)) {
                _tmpFirstUserMsg = null;
              } else {
                _tmpFirstUserMsg = _cursor.getString(_cursorIndexOfFirstUserMsg);
              }
            }
            final String _tmpSource;
            if (_cursorIndexOfSource == -1) {
              _tmpSource = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfSource)) {
                _tmpSource = null;
              } else {
                _tmpSource = _cursor.getString(_cursorIndexOfSource);
              }
            }
            final long _tmpCreatedAt;
            if (_cursorIndexOfCreatedAt == -1) {
              _tmpCreatedAt = 0;
            } else {
              _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            }
            final long _tmpUpdatedAt;
            if (_cursorIndexOfUpdatedAt == -1) {
              _tmpUpdatedAt = 0;
            } else {
              _tmpUpdatedAt = _cursor.getLong(_cursorIndexOfUpdatedAt);
            }
            final int _tmpMsgCount;
            if (_cursorIndexOfMsgCount == -1) {
              _tmpMsgCount = 0;
            } else {
              _tmpMsgCount = _cursor.getInt(_cursorIndexOfMsgCount);
            }
            final String _tmpFolderId;
            if (_cursorIndexOfFolderId == -1) {
              _tmpFolderId = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfFolderId)) {
                _tmpFolderId = null;
              } else {
                _tmpFolderId = _cursor.getString(_cursorIndexOfFolderId);
              }
            }
            final String _tmpCategory;
            if (_cursorIndexOfCategory == -1) {
              _tmpCategory = null;
            } else {
              if (_cursor.isNull(_cursorIndexOfCategory)) {
                _tmpCategory = null;
              } else {
                _tmpCategory = _cursor.getString(_cursorIndexOfCategory);
              }
            }
            _item = new SessionMetaRow(_tmpId,_tmpTitle,_tmpFirstUserMsg,_tmpSource,_tmpCreatedAt,_tmpUpdatedAt,_tmpMsgCount,_tmpFolderId,_tmpCategory);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }
    }, $completion);
  }

  @Override
  public Object runMessageSearchQuery(final SupportSQLiteQuery query,
      final Continuation<? super List<MessageSearchRow>> $completion) {
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<MessageSearchRow>>() {
      @Override
      @NonNull
      public List<MessageSearchRow> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, query, false, null);
        try {
          final int _cursorIndexOfSessionId = CursorUtil.getColumnIndex(_cursor, "session_id");
          final int _cursorIndexOfId = CursorUtil.getColumnIndex(_cursor, "id");
          final int _cursorIndexOfRole = CursorUtil.getColumnIndex(_cursor, "role");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndex(_cursor, "created_at");
          final int _cursorIndexOfPartsJson = CursorUtil.getColumnIndex(_cursor, "parts_json");
          final List<MessageSearchRow> _result = new ArrayList<MessageSearchRow>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final MessageSearchRow _item;
            final String _tmpSessionId;
            if (_cursorIndexOfSessionId == -1) {
              _tmpSessionId = null;
            } else {
              _tmpSessionId = _cursor.getString(_cursorIndexOfSessionId);
            }
            final String _tmpId;
            if (_cursorIndexOfId == -1) {
              _tmpId = null;
            } else {
              _tmpId = _cursor.getString(_cursorIndexOfId);
            }
            final String _tmpRole;
            if (_cursorIndexOfRole == -1) {
              _tmpRole = null;
            } else {
              _tmpRole = _cursor.getString(_cursorIndexOfRole);
            }
            final long _tmpCreatedAt;
            if (_cursorIndexOfCreatedAt == -1) {
              _tmpCreatedAt = 0;
            } else {
              _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            }
            final String _tmpPartsJson;
            if (_cursorIndexOfPartsJson == -1) {
              _tmpPartsJson = null;
            } else {
              _tmpPartsJson = _cursor.getString(_cursorIndexOfPartsJson);
            }
            _item = new MessageSearchRow(_tmpSessionId,_tmpId,_tmpRole,_tmpCreatedAt,_tmpPartsJson);
            _result.add(_item);
          }
          return _result;
        } finally {
          _cursor.close();
        }
      }
    }, $completion);
  }

  @NonNull
  public static List<Class<?>> getRequiredConverters() {
    return Collections.emptyList();
  }
}
