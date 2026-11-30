package com.openminis.app.data.db;

import androidx.annotation.NonNull;
import androidx.room.DatabaseConfiguration;
import androidx.room.InvalidationTracker;
import androidx.room.RoomDatabase;
import androidx.room.RoomOpenHelper;
import androidx.room.migration.AutoMigrationSpec;
import androidx.room.migration.Migration;
import androidx.room.util.DBUtil;
import androidx.room.util.TableInfo;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import java.lang.Class;
import java.lang.Override;
import java.lang.String;
import java.lang.SuppressWarnings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.Generated;

@Generated("androidx.room.RoomProcessor")
@SuppressWarnings({"unchecked", "deprecation"})
public final class ProviderDatabase_Impl extends ProviderDatabase {
  private volatile ProviderConfigDao _providerConfigDao;

  @Override
  @NonNull
  protected SupportSQLiteOpenHelper createOpenHelper(@NonNull final DatabaseConfiguration config) {
    final SupportSQLiteOpenHelper.Callback _openCallback = new RoomOpenHelper(config, new RoomOpenHelper.Delegate(4) {
      @Override
      public void createAllTables(@NonNull final SupportSQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `provider_instances` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, `provider_type` TEXT NOT NULL, `credential_type` TEXT NOT NULL, `custom_base_url` TEXT, `append_v1_suffix` INTEGER NOT NULL, `use_responses_api` INTEGER NOT NULL, `azure_mode` INTEGER NOT NULL, `image_endpoint_mode` TEXT, `image_endpoint_resolved` TEXT, `custom_user_agent` TEXT, `is_enabled` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))");
        db.execSQL("CREATE TABLE IF NOT EXISTS `provider_model_entries` (`id` TEXT NOT NULL, `provider_instance_id` TEXT NOT NULL, `base_model_json` TEXT NOT NULL, `overrides_json` TEXT, `is_custom` INTEGER NOT NULL, `is_hidden` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL, `user_modified_at` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`provider_instance_id`) REFERENCES `provider_instances`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_model_entries_provider_instance_id` ON `provider_model_entries` (`provider_instance_id`)");
        db.execSQL("CREATE TABLE IF NOT EXISTS `provider_model_groups` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `strategy` TEXT NOT NULL, `fallback_strategy` TEXT NOT NULL, `default_thinking_level` TEXT, `context_limit_tokens` INTEGER, `last_context_limit_tokens` INTEGER, `member_entry_ids_json` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))");
        db.execSQL("CREATE TABLE IF NOT EXISTS `provider_agent_loop_ids` (`kind` TEXT NOT NULL, `target_id` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, PRIMARY KEY(`kind`, `target_id`))");
        db.execSQL("CREATE TABLE IF NOT EXISTS `provider_config_meta` (`key` TEXT NOT NULL, `value` TEXT, PRIMARY KEY(`key`))");
        db.execSQL("CREATE TABLE IF NOT EXISTS `provider_thinking_rules` (`id` TEXT NOT NULL, `provider_instance_id` TEXT NOT NULL, `label` TEXT NOT NULL, `scope_kind` TEXT NOT NULL, `scope_pattern` TEXT, `wire_format_json` TEXT, `reasoning_echo_json` TEXT, `sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_thinking_rules_provider_instance_id` ON `provider_thinking_rules` (`provider_instance_id`)");
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)");
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '728a7352098cf04bdd5ae4794493998a')");
      }

      @Override
      public void dropAllTables(@NonNull final SupportSQLiteDatabase db) {
        db.execSQL("DROP TABLE IF EXISTS `provider_instances`");
        db.execSQL("DROP TABLE IF EXISTS `provider_model_entries`");
        db.execSQL("DROP TABLE IF EXISTS `provider_model_groups`");
        db.execSQL("DROP TABLE IF EXISTS `provider_agent_loop_ids`");
        db.execSQL("DROP TABLE IF EXISTS `provider_config_meta`");
        db.execSQL("DROP TABLE IF EXISTS `provider_thinking_rules`");
        final List<? extends RoomDatabase.Callback> _callbacks = mCallbacks;
        if (_callbacks != null) {
          for (RoomDatabase.Callback _callback : _callbacks) {
            _callback.onDestructiveMigration(db);
          }
        }
      }

      @Override
      public void onCreate(@NonNull final SupportSQLiteDatabase db) {
        final List<? extends RoomDatabase.Callback> _callbacks = mCallbacks;
        if (_callbacks != null) {
          for (RoomDatabase.Callback _callback : _callbacks) {
            _callback.onCreate(db);
          }
        }
      }

      @Override
      public void onOpen(@NonNull final SupportSQLiteDatabase db) {
        mDatabase = db;
        db.execSQL("PRAGMA foreign_keys = ON");
        internalInitInvalidationTracker(db);
        final List<? extends RoomDatabase.Callback> _callbacks = mCallbacks;
        if (_callbacks != null) {
          for (RoomDatabase.Callback _callback : _callbacks) {
            _callback.onOpen(db);
          }
        }
      }

      @Override
      public void onPreMigrate(@NonNull final SupportSQLiteDatabase db) {
        DBUtil.dropFtsSyncTriggers(db);
      }

      @Override
      public void onPostMigrate(@NonNull final SupportSQLiteDatabase db) {
      }

      @Override
      @NonNull
      public RoomOpenHelper.ValidationResult onValidateSchema(
          @NonNull final SupportSQLiteDatabase db) {
        final HashMap<String, TableInfo.Column> _columnsProviderInstances = new HashMap<String, TableInfo.Column>(14);
        _columnsProviderInstances.put("id", new TableInfo.Column("id", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("label", new TableInfo.Column("label", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("provider_type", new TableInfo.Column("provider_type", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("credential_type", new TableInfo.Column("credential_type", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("custom_base_url", new TableInfo.Column("custom_base_url", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("append_v1_suffix", new TableInfo.Column("append_v1_suffix", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("use_responses_api", new TableInfo.Column("use_responses_api", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("azure_mode", new TableInfo.Column("azure_mode", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("image_endpoint_mode", new TableInfo.Column("image_endpoint_mode", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("image_endpoint_resolved", new TableInfo.Column("image_endpoint_resolved", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("custom_user_agent", new TableInfo.Column("custom_user_agent", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("is_enabled", new TableInfo.Column("is_enabled", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("sort_order", new TableInfo.Column("sort_order", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderInstances.put("created_at", new TableInfo.Column("created_at", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        final HashSet<TableInfo.ForeignKey> _foreignKeysProviderInstances = new HashSet<TableInfo.ForeignKey>(0);
        final HashSet<TableInfo.Index> _indicesProviderInstances = new HashSet<TableInfo.Index>(0);
        final TableInfo _infoProviderInstances = new TableInfo("provider_instances", _columnsProviderInstances, _foreignKeysProviderInstances, _indicesProviderInstances);
        final TableInfo _existingProviderInstances = TableInfo.read(db, "provider_instances");
        if (!_infoProviderInstances.equals(_existingProviderInstances)) {
          return new RoomOpenHelper.ValidationResult(false, "provider_instances(com.openminis.app.data.db.ProviderInstanceEntity).\n"
                  + " Expected:\n" + _infoProviderInstances + "\n"
                  + " Found:\n" + _existingProviderInstances);
        }
        final HashMap<String, TableInfo.Column> _columnsProviderModelEntries = new HashMap<String, TableInfo.Column>(8);
        _columnsProviderModelEntries.put("id", new TableInfo.Column("id", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("provider_instance_id", new TableInfo.Column("provider_instance_id", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("base_model_json", new TableInfo.Column("base_model_json", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("overrides_json", new TableInfo.Column("overrides_json", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("is_custom", new TableInfo.Column("is_custom", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("is_hidden", new TableInfo.Column("is_hidden", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("sort_order", new TableInfo.Column("sort_order", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelEntries.put("user_modified_at", new TableInfo.Column("user_modified_at", "INTEGER", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        final HashSet<TableInfo.ForeignKey> _foreignKeysProviderModelEntries = new HashSet<TableInfo.ForeignKey>(1);
        _foreignKeysProviderModelEntries.add(new TableInfo.ForeignKey("provider_instances", "CASCADE", "NO ACTION", Arrays.asList("provider_instance_id"), Arrays.asList("id")));
        final HashSet<TableInfo.Index> _indicesProviderModelEntries = new HashSet<TableInfo.Index>(1);
        _indicesProviderModelEntries.add(new TableInfo.Index("index_provider_model_entries_provider_instance_id", false, Arrays.asList("provider_instance_id"), Arrays.asList("ASC")));
        final TableInfo _infoProviderModelEntries = new TableInfo("provider_model_entries", _columnsProviderModelEntries, _foreignKeysProviderModelEntries, _indicesProviderModelEntries);
        final TableInfo _existingProviderModelEntries = TableInfo.read(db, "provider_model_entries");
        if (!_infoProviderModelEntries.equals(_existingProviderModelEntries)) {
          return new RoomOpenHelper.ValidationResult(false, "provider_model_entries(com.openminis.app.data.db.ProviderModelEntryEntity).\n"
                  + " Expected:\n" + _infoProviderModelEntries + "\n"
                  + " Found:\n" + _existingProviderModelEntries);
        }
        final HashMap<String, TableInfo.Column> _columnsProviderModelGroups = new HashMap<String, TableInfo.Column>(9);
        _columnsProviderModelGroups.put("id", new TableInfo.Column("id", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("name", new TableInfo.Column("name", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("strategy", new TableInfo.Column("strategy", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("fallback_strategy", new TableInfo.Column("fallback_strategy", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("default_thinking_level", new TableInfo.Column("default_thinking_level", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("context_limit_tokens", new TableInfo.Column("context_limit_tokens", "INTEGER", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("last_context_limit_tokens", new TableInfo.Column("last_context_limit_tokens", "INTEGER", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("member_entry_ids_json", new TableInfo.Column("member_entry_ids_json", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderModelGroups.put("sort_order", new TableInfo.Column("sort_order", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        final HashSet<TableInfo.ForeignKey> _foreignKeysProviderModelGroups = new HashSet<TableInfo.ForeignKey>(0);
        final HashSet<TableInfo.Index> _indicesProviderModelGroups = new HashSet<TableInfo.Index>(0);
        final TableInfo _infoProviderModelGroups = new TableInfo("provider_model_groups", _columnsProviderModelGroups, _foreignKeysProviderModelGroups, _indicesProviderModelGroups);
        final TableInfo _existingProviderModelGroups = TableInfo.read(db, "provider_model_groups");
        if (!_infoProviderModelGroups.equals(_existingProviderModelGroups)) {
          return new RoomOpenHelper.ValidationResult(false, "provider_model_groups(com.openminis.app.data.db.ProviderModelGroupEntity).\n"
                  + " Expected:\n" + _infoProviderModelGroups + "\n"
                  + " Found:\n" + _existingProviderModelGroups);
        }
        final HashMap<String, TableInfo.Column> _columnsProviderAgentLoopIds = new HashMap<String, TableInfo.Column>(3);
        _columnsProviderAgentLoopIds.put("kind", new TableInfo.Column("kind", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderAgentLoopIds.put("target_id", new TableInfo.Column("target_id", "TEXT", true, 2, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderAgentLoopIds.put("sort_order", new TableInfo.Column("sort_order", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        final HashSet<TableInfo.ForeignKey> _foreignKeysProviderAgentLoopIds = new HashSet<TableInfo.ForeignKey>(0);
        final HashSet<TableInfo.Index> _indicesProviderAgentLoopIds = new HashSet<TableInfo.Index>(0);
        final TableInfo _infoProviderAgentLoopIds = new TableInfo("provider_agent_loop_ids", _columnsProviderAgentLoopIds, _foreignKeysProviderAgentLoopIds, _indicesProviderAgentLoopIds);
        final TableInfo _existingProviderAgentLoopIds = TableInfo.read(db, "provider_agent_loop_ids");
        if (!_infoProviderAgentLoopIds.equals(_existingProviderAgentLoopIds)) {
          return new RoomOpenHelper.ValidationResult(false, "provider_agent_loop_ids(com.openminis.app.data.db.ProviderAgentLoopIdEntity).\n"
                  + " Expected:\n" + _infoProviderAgentLoopIds + "\n"
                  + " Found:\n" + _existingProviderAgentLoopIds);
        }
        final HashMap<String, TableInfo.Column> _columnsProviderConfigMeta = new HashMap<String, TableInfo.Column>(2);
        _columnsProviderConfigMeta.put("key", new TableInfo.Column("key", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderConfigMeta.put("value", new TableInfo.Column("value", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        final HashSet<TableInfo.ForeignKey> _foreignKeysProviderConfigMeta = new HashSet<TableInfo.ForeignKey>(0);
        final HashSet<TableInfo.Index> _indicesProviderConfigMeta = new HashSet<TableInfo.Index>(0);
        final TableInfo _infoProviderConfigMeta = new TableInfo("provider_config_meta", _columnsProviderConfigMeta, _foreignKeysProviderConfigMeta, _indicesProviderConfigMeta);
        final TableInfo _existingProviderConfigMeta = TableInfo.read(db, "provider_config_meta");
        if (!_infoProviderConfigMeta.equals(_existingProviderConfigMeta)) {
          return new RoomOpenHelper.ValidationResult(false, "provider_config_meta(com.openminis.app.data.db.ProviderConfigMetaEntity).\n"
                  + " Expected:\n" + _infoProviderConfigMeta + "\n"
                  + " Found:\n" + _existingProviderConfigMeta);
        }
        final HashMap<String, TableInfo.Column> _columnsProviderThinkingRules = new HashMap<String, TableInfo.Column>(8);
        _columnsProviderThinkingRules.put("id", new TableInfo.Column("id", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("provider_instance_id", new TableInfo.Column("provider_instance_id", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("label", new TableInfo.Column("label", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("scope_kind", new TableInfo.Column("scope_kind", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("scope_pattern", new TableInfo.Column("scope_pattern", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("wire_format_json", new TableInfo.Column("wire_format_json", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("reasoning_echo_json", new TableInfo.Column("reasoning_echo_json", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY));
        _columnsProviderThinkingRules.put("sort_order", new TableInfo.Column("sort_order", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY));
        final HashSet<TableInfo.ForeignKey> _foreignKeysProviderThinkingRules = new HashSet<TableInfo.ForeignKey>(0);
        final HashSet<TableInfo.Index> _indicesProviderThinkingRules = new HashSet<TableInfo.Index>(1);
        _indicesProviderThinkingRules.add(new TableInfo.Index("index_provider_thinking_rules_provider_instance_id", false, Arrays.asList("provider_instance_id"), Arrays.asList("ASC")));
        final TableInfo _infoProviderThinkingRules = new TableInfo("provider_thinking_rules", _columnsProviderThinkingRules, _foreignKeysProviderThinkingRules, _indicesProviderThinkingRules);
        final TableInfo _existingProviderThinkingRules = TableInfo.read(db, "provider_thinking_rules");
        if (!_infoProviderThinkingRules.equals(_existingProviderThinkingRules)) {
          return new RoomOpenHelper.ValidationResult(false, "provider_thinking_rules(com.openminis.app.data.db.ProviderThinkingRuleEntity).\n"
                  + " Expected:\n" + _infoProviderThinkingRules + "\n"
                  + " Found:\n" + _existingProviderThinkingRules);
        }
        return new RoomOpenHelper.ValidationResult(true, null);
      }
    }, "728a7352098cf04bdd5ae4794493998a", "470d867cac6e0fbbd5e3657b8bc15441");
    final SupportSQLiteOpenHelper.Configuration _sqliteConfig = SupportSQLiteOpenHelper.Configuration.builder(config.context).name(config.name).callback(_openCallback).build();
    final SupportSQLiteOpenHelper _helper = config.sqliteOpenHelperFactory.create(_sqliteConfig);
    return _helper;
  }

  @Override
  @NonNull
  protected InvalidationTracker createInvalidationTracker() {
    final HashMap<String, String> _shadowTablesMap = new HashMap<String, String>(0);
    final HashMap<String, Set<String>> _viewTables = new HashMap<String, Set<String>>(0);
    return new InvalidationTracker(this, _shadowTablesMap, _viewTables, "provider_instances","provider_model_entries","provider_model_groups","provider_agent_loop_ids","provider_config_meta","provider_thinking_rules");
  }

  @Override
  public void clearAllTables() {
    super.assertNotMainThread();
    final SupportSQLiteDatabase _db = super.getOpenHelper().getWritableDatabase();
    final boolean _supportsDeferForeignKeys = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP;
    try {
      if (!_supportsDeferForeignKeys) {
        _db.execSQL("PRAGMA foreign_keys = FALSE");
      }
      super.beginTransaction();
      if (_supportsDeferForeignKeys) {
        _db.execSQL("PRAGMA defer_foreign_keys = TRUE");
      }
      _db.execSQL("DELETE FROM `provider_instances`");
      _db.execSQL("DELETE FROM `provider_model_entries`");
      _db.execSQL("DELETE FROM `provider_model_groups`");
      _db.execSQL("DELETE FROM `provider_agent_loop_ids`");
      _db.execSQL("DELETE FROM `provider_config_meta`");
      _db.execSQL("DELETE FROM `provider_thinking_rules`");
      super.setTransactionSuccessful();
    } finally {
      super.endTransaction();
      if (!_supportsDeferForeignKeys) {
        _db.execSQL("PRAGMA foreign_keys = TRUE");
      }
      _db.query("PRAGMA wal_checkpoint(FULL)").close();
      if (!_db.inTransaction()) {
        _db.execSQL("VACUUM");
      }
    }
  }

  @Override
  @NonNull
  protected Map<Class<?>, List<Class<?>>> getRequiredTypeConverters() {
    final HashMap<Class<?>, List<Class<?>>> _typeConvertersMap = new HashMap<Class<?>, List<Class<?>>>();
    _typeConvertersMap.put(ProviderConfigDao.class, ProviderConfigDao_Impl.getRequiredConverters());
    return _typeConvertersMap;
  }

  @Override
  @NonNull
  public Set<Class<? extends AutoMigrationSpec>> getRequiredAutoMigrationSpecs() {
    final HashSet<Class<? extends AutoMigrationSpec>> _autoMigrationSpecsSet = new HashSet<Class<? extends AutoMigrationSpec>>();
    return _autoMigrationSpecsSet;
  }

  @Override
  @NonNull
  public List<Migration> getAutoMigrations(
      @NonNull final Map<Class<? extends AutoMigrationSpec>, AutoMigrationSpec> autoMigrationSpecs) {
    final List<Migration> _autoMigrations = new ArrayList<Migration>();
    return _autoMigrations;
  }

  @Override
  public ProviderConfigDao providerConfigDao() {
    if (_providerConfigDao != null) {
      return _providerConfigDao;
    } else {
      synchronized(this) {
        if(_providerConfigDao == null) {
          _providerConfigDao = new ProviderConfigDao_Impl(this);
        }
        return _providerConfigDao;
      }
    }
  }
}
