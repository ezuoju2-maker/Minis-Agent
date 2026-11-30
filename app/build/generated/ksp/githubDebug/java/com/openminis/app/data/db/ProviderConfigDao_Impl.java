package com.openminis.app.data.db;

import android.database.Cursor;
import android.os.CancellationSignal;
import androidx.annotation.NonNull;
import androidx.room.CoroutinesRoom;
import androidx.room.EntityInsertionAdapter;
import androidx.room.RoomDatabase;
import androidx.room.RoomDatabaseKt;
import androidx.room.RoomSQLiteQuery;
import androidx.room.SharedSQLiteStatement;
import androidx.room.util.CursorUtil;
import androidx.room.util.DBUtil;
import androidx.sqlite.db.SupportSQLiteStatement;
import java.lang.Class;
import java.lang.Exception;
import java.lang.Integer;
import java.lang.Long;
import java.lang.Object;
import java.lang.Override;
import java.lang.String;
import java.lang.SuppressWarnings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import javax.annotation.processing.Generated;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

@Generated("androidx.room.RoomProcessor")
@SuppressWarnings({"unchecked", "deprecation"})
public final class ProviderConfigDao_Impl implements ProviderConfigDao {
  private final RoomDatabase __db;

  private final EntityInsertionAdapter<ProviderInstanceEntity> __insertionAdapterOfProviderInstanceEntity;

  private final EntityInsertionAdapter<ProviderModelEntryEntity> __insertionAdapterOfProviderModelEntryEntity;

  private final EntityInsertionAdapter<ProviderModelGroupEntity> __insertionAdapterOfProviderModelGroupEntity;

  private final EntityInsertionAdapter<ProviderAgentLoopIdEntity> __insertionAdapterOfProviderAgentLoopIdEntity;

  private final EntityInsertionAdapter<ProviderConfigMetaEntity> __insertionAdapterOfProviderConfigMetaEntity;

  private final EntityInsertionAdapter<ProviderThinkingRuleEntity> __insertionAdapterOfProviderThinkingRuleEntity;

  private final SharedSQLiteStatement __preparedStmtOfClearInstances;

  private final SharedSQLiteStatement __preparedStmtOfClearEntries;

  private final SharedSQLiteStatement __preparedStmtOfClearGroups;

  private final SharedSQLiteStatement __preparedStmtOfClearAgentLoopIds;

  private final SharedSQLiteStatement __preparedStmtOfClearMeta;

  private final SharedSQLiteStatement __preparedStmtOfDeleteThinkingRule;

  private final SharedSQLiteStatement __preparedStmtOfDeleteThinkingRulesForInstance;

  public ProviderConfigDao_Impl(@NonNull final RoomDatabase __db) {
    this.__db = __db;
    this.__insertionAdapterOfProviderInstanceEntity = new EntityInsertionAdapter<ProviderInstanceEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `provider_instances` (`id`,`label`,`provider_type`,`credential_type`,`custom_base_url`,`append_v1_suffix`,`use_responses_api`,`azure_mode`,`image_endpoint_mode`,`image_endpoint_resolved`,`custom_user_agent`,`is_enabled`,`sort_order`,`created_at`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ProviderInstanceEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getLabel());
        statement.bindString(3, entity.getProviderType());
        statement.bindString(4, entity.getCredentialType());
        if (entity.getCustomBaseURL() == null) {
          statement.bindNull(5);
        } else {
          statement.bindString(5, entity.getCustomBaseURL());
        }
        statement.bindLong(6, entity.getAppendV1Suffix());
        statement.bindLong(7, entity.getUseResponsesAPI());
        statement.bindLong(8, entity.getAzureMode());
        if (entity.getImageEndpointMode() == null) {
          statement.bindNull(9);
        } else {
          statement.bindString(9, entity.getImageEndpointMode());
        }
        if (entity.getImageEndpointResolved() == null) {
          statement.bindNull(10);
        } else {
          statement.bindString(10, entity.getImageEndpointResolved());
        }
        if (entity.getCustomUserAgent() == null) {
          statement.bindNull(11);
        } else {
          statement.bindString(11, entity.getCustomUserAgent());
        }
        statement.bindLong(12, entity.isEnabled());
        statement.bindLong(13, entity.getSortOrder());
        statement.bindLong(14, entity.getCreatedAt());
      }
    };
    this.__insertionAdapterOfProviderModelEntryEntity = new EntityInsertionAdapter<ProviderModelEntryEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `provider_model_entries` (`id`,`provider_instance_id`,`base_model_json`,`overrides_json`,`is_custom`,`is_hidden`,`sort_order`,`user_modified_at`) VALUES (?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ProviderModelEntryEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getProviderInstanceId());
        statement.bindString(3, entity.getBaseModelJson());
        if (entity.getOverridesJson() == null) {
          statement.bindNull(4);
        } else {
          statement.bindString(4, entity.getOverridesJson());
        }
        statement.bindLong(5, entity.isCustom());
        statement.bindLong(6, entity.isHidden());
        statement.bindLong(7, entity.getSortOrder());
        if (entity.getUserModifiedAt() == null) {
          statement.bindNull(8);
        } else {
          statement.bindLong(8, entity.getUserModifiedAt());
        }
      }
    };
    this.__insertionAdapterOfProviderModelGroupEntity = new EntityInsertionAdapter<ProviderModelGroupEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `provider_model_groups` (`id`,`name`,`strategy`,`fallback_strategy`,`default_thinking_level`,`context_limit_tokens`,`last_context_limit_tokens`,`member_entry_ids_json`,`sort_order`) VALUES (?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ProviderModelGroupEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getName());
        statement.bindString(3, entity.getStrategy());
        statement.bindString(4, entity.getFallbackStrategy());
        if (entity.getDefaultThinkingLevel() == null) {
          statement.bindNull(5);
        } else {
          statement.bindString(5, entity.getDefaultThinkingLevel());
        }
        if (entity.getContextLimitTokens() == null) {
          statement.bindNull(6);
        } else {
          statement.bindLong(6, entity.getContextLimitTokens());
        }
        if (entity.getLastContextLimitTokens() == null) {
          statement.bindNull(7);
        } else {
          statement.bindLong(7, entity.getLastContextLimitTokens());
        }
        statement.bindString(8, entity.getMemberEntryIdsJson());
        statement.bindLong(9, entity.getSortOrder());
      }
    };
    this.__insertionAdapterOfProviderAgentLoopIdEntity = new EntityInsertionAdapter<ProviderAgentLoopIdEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `provider_agent_loop_ids` (`kind`,`target_id`,`sort_order`) VALUES (?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ProviderAgentLoopIdEntity entity) {
        statement.bindString(1, entity.getKind());
        statement.bindString(2, entity.getTargetId());
        statement.bindLong(3, entity.getSortOrder());
      }
    };
    this.__insertionAdapterOfProviderConfigMetaEntity = new EntityInsertionAdapter<ProviderConfigMetaEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `provider_config_meta` (`key`,`value`) VALUES (?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ProviderConfigMetaEntity entity) {
        statement.bindString(1, entity.getKey());
        if (entity.getValue() == null) {
          statement.bindNull(2);
        } else {
          statement.bindString(2, entity.getValue());
        }
      }
    };
    this.__insertionAdapterOfProviderThinkingRuleEntity = new EntityInsertionAdapter<ProviderThinkingRuleEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `provider_thinking_rules` (`id`,`provider_instance_id`,`label`,`scope_kind`,`scope_pattern`,`wire_format_json`,`reasoning_echo_json`,`sort_order`) VALUES (?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final ProviderThinkingRuleEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getProviderInstanceId());
        statement.bindString(3, entity.getLabel());
        statement.bindString(4, entity.getScopeKind());
        if (entity.getScopePattern() == null) {
          statement.bindNull(5);
        } else {
          statement.bindString(5, entity.getScopePattern());
        }
        if (entity.getWireFormatJson() == null) {
          statement.bindNull(6);
        } else {
          statement.bindString(6, entity.getWireFormatJson());
        }
        if (entity.getReasoningEchoJson() == null) {
          statement.bindNull(7);
        } else {
          statement.bindString(7, entity.getReasoningEchoJson());
        }
        statement.bindLong(8, entity.getSortOrder());
      }
    };
    this.__preparedStmtOfClearInstances = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_instances";
        return _query;
      }
    };
    this.__preparedStmtOfClearEntries = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_model_entries";
        return _query;
      }
    };
    this.__preparedStmtOfClearGroups = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_model_groups";
        return _query;
      }
    };
    this.__preparedStmtOfClearAgentLoopIds = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_agent_loop_ids";
        return _query;
      }
    };
    this.__preparedStmtOfClearMeta = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_config_meta";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteThinkingRule = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_thinking_rules WHERE id = ?";
        return _query;
      }
    };
    this.__preparedStmtOfDeleteThinkingRulesForInstance = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM provider_thinking_rules WHERE provider_instance_id = ?";
        return _query;
      }
    };
  }

  @Override
  public Object upsertInstances(final List<ProviderInstanceEntity> rows,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfProviderInstanceEntity.insert(rows);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object upsertEntries(final List<ProviderModelEntryEntity> rows,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfProviderModelEntryEntity.insert(rows);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object upsertGroups(final List<ProviderModelGroupEntity> rows,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfProviderModelGroupEntity.insert(rows);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object upsertAgentLoopIds(final List<ProviderAgentLoopIdEntity> rows,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfProviderAgentLoopIdEntity.insert(rows);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object upsertMeta(final List<ProviderConfigMetaEntity> rows,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfProviderConfigMetaEntity.insert(rows);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object upsertThinkingRule(final ProviderThinkingRuleEntity row,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfProviderThinkingRuleEntity.insert(row);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object replaceAll(final List<ProviderInstanceEntity> instances,
      final List<ProviderModelEntryEntity> entries, final List<ProviderModelGroupEntity> groups,
      final List<ProviderAgentLoopIdEntity> loopIds, final List<ProviderConfigMetaEntity> meta,
      final Continuation<? super Unit> $completion) {
    return RoomDatabaseKt.withTransaction(__db, (__cont) -> ProviderConfigDao.DefaultImpls.replaceAll(ProviderConfigDao_Impl.this, instances, entries, groups, loopIds, meta, __cont), $completion);
  }

  @Override
  public Object replaceThinkingRules(final String instanceId,
      final List<ProviderThinkingRuleEntity> rows, final Continuation<? super Unit> $completion) {
    return RoomDatabaseKt.withTransaction(__db, (__cont) -> ProviderConfigDao.DefaultImpls.replaceThinkingRules(ProviderConfigDao_Impl.this, instanceId, rows, __cont), $completion);
  }

  @Override
  public Object clearInstances(final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfClearInstances.acquire();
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
          __preparedStmtOfClearInstances.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object clearEntries(final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfClearEntries.acquire();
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
          __preparedStmtOfClearEntries.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object clearGroups(final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfClearGroups.acquire();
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
          __preparedStmtOfClearGroups.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object clearAgentLoopIds(final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfClearAgentLoopIds.acquire();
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
          __preparedStmtOfClearAgentLoopIds.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object clearMeta(final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfClearMeta.acquire();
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
          __preparedStmtOfClearMeta.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteThinkingRule(final String id, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteThinkingRule.acquire();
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
          __preparedStmtOfDeleteThinkingRule.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteThinkingRulesForInstance(final String instanceId,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteThinkingRulesForInstance.acquire();
        int _argIndex = 1;
        _stmt.bindString(_argIndex, instanceId);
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
          __preparedStmtOfDeleteThinkingRulesForInstance.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object loadInstances(
      final Continuation<? super List<ProviderInstanceEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_instances ORDER BY sort_order ASC, created_at ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderInstanceEntity>>() {
      @Override
      @NonNull
      public List<ProviderInstanceEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfLabel = CursorUtil.getColumnIndexOrThrow(_cursor, "label");
          final int _cursorIndexOfProviderType = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_type");
          final int _cursorIndexOfCredentialType = CursorUtil.getColumnIndexOrThrow(_cursor, "credential_type");
          final int _cursorIndexOfCustomBaseURL = CursorUtil.getColumnIndexOrThrow(_cursor, "custom_base_url");
          final int _cursorIndexOfAppendV1Suffix = CursorUtil.getColumnIndexOrThrow(_cursor, "append_v1_suffix");
          final int _cursorIndexOfUseResponsesAPI = CursorUtil.getColumnIndexOrThrow(_cursor, "use_responses_api");
          final int _cursorIndexOfAzureMode = CursorUtil.getColumnIndexOrThrow(_cursor, "azure_mode");
          final int _cursorIndexOfImageEndpointMode = CursorUtil.getColumnIndexOrThrow(_cursor, "image_endpoint_mode");
          final int _cursorIndexOfImageEndpointResolved = CursorUtil.getColumnIndexOrThrow(_cursor, "image_endpoint_resolved");
          final int _cursorIndexOfCustomUserAgent = CursorUtil.getColumnIndexOrThrow(_cursor, "custom_user_agent");
          final int _cursorIndexOfIsEnabled = CursorUtil.getColumnIndexOrThrow(_cursor, "is_enabled");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final List<ProviderInstanceEntity> _result = new ArrayList<ProviderInstanceEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderInstanceEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpLabel;
            _tmpLabel = _cursor.getString(_cursorIndexOfLabel);
            final String _tmpProviderType;
            _tmpProviderType = _cursor.getString(_cursorIndexOfProviderType);
            final String _tmpCredentialType;
            _tmpCredentialType = _cursor.getString(_cursorIndexOfCredentialType);
            final String _tmpCustomBaseURL;
            if (_cursor.isNull(_cursorIndexOfCustomBaseURL)) {
              _tmpCustomBaseURL = null;
            } else {
              _tmpCustomBaseURL = _cursor.getString(_cursorIndexOfCustomBaseURL);
            }
            final int _tmpAppendV1Suffix;
            _tmpAppendV1Suffix = _cursor.getInt(_cursorIndexOfAppendV1Suffix);
            final int _tmpUseResponsesAPI;
            _tmpUseResponsesAPI = _cursor.getInt(_cursorIndexOfUseResponsesAPI);
            final int _tmpAzureMode;
            _tmpAzureMode = _cursor.getInt(_cursorIndexOfAzureMode);
            final String _tmpImageEndpointMode;
            if (_cursor.isNull(_cursorIndexOfImageEndpointMode)) {
              _tmpImageEndpointMode = null;
            } else {
              _tmpImageEndpointMode = _cursor.getString(_cursorIndexOfImageEndpointMode);
            }
            final String _tmpImageEndpointResolved;
            if (_cursor.isNull(_cursorIndexOfImageEndpointResolved)) {
              _tmpImageEndpointResolved = null;
            } else {
              _tmpImageEndpointResolved = _cursor.getString(_cursorIndexOfImageEndpointResolved);
            }
            final String _tmpCustomUserAgent;
            if (_cursor.isNull(_cursorIndexOfCustomUserAgent)) {
              _tmpCustomUserAgent = null;
            } else {
              _tmpCustomUserAgent = _cursor.getString(_cursorIndexOfCustomUserAgent);
            }
            final int _tmpIsEnabled;
            _tmpIsEnabled = _cursor.getInt(_cursorIndexOfIsEnabled);
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            _item = new ProviderInstanceEntity(_tmpId,_tmpLabel,_tmpProviderType,_tmpCredentialType,_tmpCustomBaseURL,_tmpAppendV1Suffix,_tmpUseResponsesAPI,_tmpAzureMode,_tmpImageEndpointMode,_tmpImageEndpointResolved,_tmpCustomUserAgent,_tmpIsEnabled,_tmpSortOrder,_tmpCreatedAt);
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
  public Object loadEntries(
      final Continuation<? super List<ProviderModelEntryEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_model_entries ORDER BY provider_instance_id, sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderModelEntryEntity>>() {
      @Override
      @NonNull
      public List<ProviderModelEntryEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final int _cursorIndexOfBaseModelJson = CursorUtil.getColumnIndexOrThrow(_cursor, "base_model_json");
          final int _cursorIndexOfOverridesJson = CursorUtil.getColumnIndexOrThrow(_cursor, "overrides_json");
          final int _cursorIndexOfIsCustom = CursorUtil.getColumnIndexOrThrow(_cursor, "is_custom");
          final int _cursorIndexOfIsHidden = CursorUtil.getColumnIndexOrThrow(_cursor, "is_hidden");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final int _cursorIndexOfUserModifiedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "user_modified_at");
          final List<ProviderModelEntryEntity> _result = new ArrayList<ProviderModelEntryEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderModelEntryEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpProviderInstanceId;
            _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            final String _tmpBaseModelJson;
            _tmpBaseModelJson = _cursor.getString(_cursorIndexOfBaseModelJson);
            final String _tmpOverridesJson;
            if (_cursor.isNull(_cursorIndexOfOverridesJson)) {
              _tmpOverridesJson = null;
            } else {
              _tmpOverridesJson = _cursor.getString(_cursorIndexOfOverridesJson);
            }
            final int _tmpIsCustom;
            _tmpIsCustom = _cursor.getInt(_cursorIndexOfIsCustom);
            final int _tmpIsHidden;
            _tmpIsHidden = _cursor.getInt(_cursorIndexOfIsHidden);
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            final Long _tmpUserModifiedAt;
            if (_cursor.isNull(_cursorIndexOfUserModifiedAt)) {
              _tmpUserModifiedAt = null;
            } else {
              _tmpUserModifiedAt = _cursor.getLong(_cursorIndexOfUserModifiedAt);
            }
            _item = new ProviderModelEntryEntity(_tmpId,_tmpProviderInstanceId,_tmpBaseModelJson,_tmpOverridesJson,_tmpIsCustom,_tmpIsHidden,_tmpSortOrder,_tmpUserModifiedAt);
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
  public Object loadGroups(final Continuation<? super List<ProviderModelGroupEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_model_groups ORDER BY sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderModelGroupEntity>>() {
      @Override
      @NonNull
      public List<ProviderModelGroupEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfName = CursorUtil.getColumnIndexOrThrow(_cursor, "name");
          final int _cursorIndexOfStrategy = CursorUtil.getColumnIndexOrThrow(_cursor, "strategy");
          final int _cursorIndexOfFallbackStrategy = CursorUtil.getColumnIndexOrThrow(_cursor, "fallback_strategy");
          final int _cursorIndexOfDefaultThinkingLevel = CursorUtil.getColumnIndexOrThrow(_cursor, "default_thinking_level");
          final int _cursorIndexOfContextLimitTokens = CursorUtil.getColumnIndexOrThrow(_cursor, "context_limit_tokens");
          final int _cursorIndexOfLastContextLimitTokens = CursorUtil.getColumnIndexOrThrow(_cursor, "last_context_limit_tokens");
          final int _cursorIndexOfMemberEntryIdsJson = CursorUtil.getColumnIndexOrThrow(_cursor, "member_entry_ids_json");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final List<ProviderModelGroupEntity> _result = new ArrayList<ProviderModelGroupEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderModelGroupEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpName;
            _tmpName = _cursor.getString(_cursorIndexOfName);
            final String _tmpStrategy;
            _tmpStrategy = _cursor.getString(_cursorIndexOfStrategy);
            final String _tmpFallbackStrategy;
            _tmpFallbackStrategy = _cursor.getString(_cursorIndexOfFallbackStrategy);
            final String _tmpDefaultThinkingLevel;
            if (_cursor.isNull(_cursorIndexOfDefaultThinkingLevel)) {
              _tmpDefaultThinkingLevel = null;
            } else {
              _tmpDefaultThinkingLevel = _cursor.getString(_cursorIndexOfDefaultThinkingLevel);
            }
            final Integer _tmpContextLimitTokens;
            if (_cursor.isNull(_cursorIndexOfContextLimitTokens)) {
              _tmpContextLimitTokens = null;
            } else {
              _tmpContextLimitTokens = _cursor.getInt(_cursorIndexOfContextLimitTokens);
            }
            final Integer _tmpLastContextLimitTokens;
            if (_cursor.isNull(_cursorIndexOfLastContextLimitTokens)) {
              _tmpLastContextLimitTokens = null;
            } else {
              _tmpLastContextLimitTokens = _cursor.getInt(_cursorIndexOfLastContextLimitTokens);
            }
            final String _tmpMemberEntryIdsJson;
            _tmpMemberEntryIdsJson = _cursor.getString(_cursorIndexOfMemberEntryIdsJson);
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            _item = new ProviderModelGroupEntity(_tmpId,_tmpName,_tmpStrategy,_tmpFallbackStrategy,_tmpDefaultThinkingLevel,_tmpContextLimitTokens,_tmpLastContextLimitTokens,_tmpMemberEntryIdsJson,_tmpSortOrder);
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
  public Object loadAgentLoopIds(
      final Continuation<? super List<ProviderAgentLoopIdEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_agent_loop_ids ORDER BY kind, sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderAgentLoopIdEntity>>() {
      @Override
      @NonNull
      public List<ProviderAgentLoopIdEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfKind = CursorUtil.getColumnIndexOrThrow(_cursor, "kind");
          final int _cursorIndexOfTargetId = CursorUtil.getColumnIndexOrThrow(_cursor, "target_id");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final List<ProviderAgentLoopIdEntity> _result = new ArrayList<ProviderAgentLoopIdEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderAgentLoopIdEntity _item;
            final String _tmpKind;
            _tmpKind = _cursor.getString(_cursorIndexOfKind);
            final String _tmpTargetId;
            _tmpTargetId = _cursor.getString(_cursorIndexOfTargetId);
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            _item = new ProviderAgentLoopIdEntity(_tmpKind,_tmpTargetId,_tmpSortOrder);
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
  public Object loadMeta(final Continuation<? super List<ProviderConfigMetaEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_config_meta";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderConfigMetaEntity>>() {
      @Override
      @NonNull
      public List<ProviderConfigMetaEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfKey = CursorUtil.getColumnIndexOrThrow(_cursor, "key");
          final int _cursorIndexOfValue = CursorUtil.getColumnIndexOrThrow(_cursor, "value");
          final List<ProviderConfigMetaEntity> _result = new ArrayList<ProviderConfigMetaEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderConfigMetaEntity _item;
            final String _tmpKey;
            _tmpKey = _cursor.getString(_cursorIndexOfKey);
            final String _tmpValue;
            if (_cursor.isNull(_cursorIndexOfValue)) {
              _tmpValue = null;
            } else {
              _tmpValue = _cursor.getString(_cursorIndexOfValue);
            }
            _item = new ProviderConfigMetaEntity(_tmpKey,_tmpValue);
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
  public Object instanceCount(final Continuation<? super Integer> $completion) {
    final String _sql = "SELECT COUNT(*) FROM provider_instances";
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
  public Object loadThinkingRules(final String instanceId,
      final Continuation<? super List<ProviderThinkingRuleEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_thinking_rules WHERE provider_instance_id = ? ORDER BY sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, instanceId);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderThinkingRuleEntity>>() {
      @Override
      @NonNull
      public List<ProviderThinkingRuleEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final int _cursorIndexOfLabel = CursorUtil.getColumnIndexOrThrow(_cursor, "label");
          final int _cursorIndexOfScopeKind = CursorUtil.getColumnIndexOrThrow(_cursor, "scope_kind");
          final int _cursorIndexOfScopePattern = CursorUtil.getColumnIndexOrThrow(_cursor, "scope_pattern");
          final int _cursorIndexOfWireFormatJson = CursorUtil.getColumnIndexOrThrow(_cursor, "wire_format_json");
          final int _cursorIndexOfReasoningEchoJson = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_echo_json");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final List<ProviderThinkingRuleEntity> _result = new ArrayList<ProviderThinkingRuleEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderThinkingRuleEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpProviderInstanceId;
            _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            final String _tmpLabel;
            _tmpLabel = _cursor.getString(_cursorIndexOfLabel);
            final String _tmpScopeKind;
            _tmpScopeKind = _cursor.getString(_cursorIndexOfScopeKind);
            final String _tmpScopePattern;
            if (_cursor.isNull(_cursorIndexOfScopePattern)) {
              _tmpScopePattern = null;
            } else {
              _tmpScopePattern = _cursor.getString(_cursorIndexOfScopePattern);
            }
            final String _tmpWireFormatJson;
            if (_cursor.isNull(_cursorIndexOfWireFormatJson)) {
              _tmpWireFormatJson = null;
            } else {
              _tmpWireFormatJson = _cursor.getString(_cursorIndexOfWireFormatJson);
            }
            final String _tmpReasoningEchoJson;
            if (_cursor.isNull(_cursorIndexOfReasoningEchoJson)) {
              _tmpReasoningEchoJson = null;
            } else {
              _tmpReasoningEchoJson = _cursor.getString(_cursorIndexOfReasoningEchoJson);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            _item = new ProviderThinkingRuleEntity(_tmpId,_tmpProviderInstanceId,_tmpLabel,_tmpScopeKind,_tmpScopePattern,_tmpWireFormatJson,_tmpReasoningEchoJson,_tmpSortOrder);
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
  public Object loadAllThinkingRules(
      final Continuation<? super List<ProviderThinkingRuleEntity>> $completion) {
    final String _sql = "SELECT * FROM provider_thinking_rules ORDER BY provider_instance_id, sort_order ASC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<ProviderThinkingRuleEntity>>() {
      @Override
      @NonNull
      public List<ProviderThinkingRuleEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfProviderInstanceId = CursorUtil.getColumnIndexOrThrow(_cursor, "provider_instance_id");
          final int _cursorIndexOfLabel = CursorUtil.getColumnIndexOrThrow(_cursor, "label");
          final int _cursorIndexOfScopeKind = CursorUtil.getColumnIndexOrThrow(_cursor, "scope_kind");
          final int _cursorIndexOfScopePattern = CursorUtil.getColumnIndexOrThrow(_cursor, "scope_pattern");
          final int _cursorIndexOfWireFormatJson = CursorUtil.getColumnIndexOrThrow(_cursor, "wire_format_json");
          final int _cursorIndexOfReasoningEchoJson = CursorUtil.getColumnIndexOrThrow(_cursor, "reasoning_echo_json");
          final int _cursorIndexOfSortOrder = CursorUtil.getColumnIndexOrThrow(_cursor, "sort_order");
          final List<ProviderThinkingRuleEntity> _result = new ArrayList<ProviderThinkingRuleEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final ProviderThinkingRuleEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpProviderInstanceId;
            _tmpProviderInstanceId = _cursor.getString(_cursorIndexOfProviderInstanceId);
            final String _tmpLabel;
            _tmpLabel = _cursor.getString(_cursorIndexOfLabel);
            final String _tmpScopeKind;
            _tmpScopeKind = _cursor.getString(_cursorIndexOfScopeKind);
            final String _tmpScopePattern;
            if (_cursor.isNull(_cursorIndexOfScopePattern)) {
              _tmpScopePattern = null;
            } else {
              _tmpScopePattern = _cursor.getString(_cursorIndexOfScopePattern);
            }
            final String _tmpWireFormatJson;
            if (_cursor.isNull(_cursorIndexOfWireFormatJson)) {
              _tmpWireFormatJson = null;
            } else {
              _tmpWireFormatJson = _cursor.getString(_cursorIndexOfWireFormatJson);
            }
            final String _tmpReasoningEchoJson;
            if (_cursor.isNull(_cursorIndexOfReasoningEchoJson)) {
              _tmpReasoningEchoJson = null;
            } else {
              _tmpReasoningEchoJson = _cursor.getString(_cursorIndexOfReasoningEchoJson);
            }
            final int _tmpSortOrder;
            _tmpSortOrder = _cursor.getInt(_cursorIndexOfSortOrder);
            _item = new ProviderThinkingRuleEntity(_tmpId,_tmpProviderInstanceId,_tmpLabel,_tmpScopeKind,_tmpScopePattern,_tmpWireFormatJson,_tmpReasoningEchoJson,_tmpSortOrder);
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

  @NonNull
  public static List<Class<?>> getRequiredConverters() {
    return Collections.emptyList();
  }
}
