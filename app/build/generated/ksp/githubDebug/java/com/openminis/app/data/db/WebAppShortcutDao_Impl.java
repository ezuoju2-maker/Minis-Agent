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
import androidx.sqlite.db.SupportSQLiteStatement;
import java.lang.Class;
import java.lang.Exception;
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
public final class WebAppShortcutDao_Impl implements WebAppShortcutDao {
  private final RoomDatabase __db;

  private final EntityInsertionAdapter<WebAppShortcutEntity> __insertionAdapterOfWebAppShortcutEntity;

  private final EntityDeletionOrUpdateAdapter<WebAppShortcutEntity> __deletionAdapterOfWebAppShortcutEntity;

  private final EntityDeletionOrUpdateAdapter<WebAppShortcutEntity> __updateAdapterOfWebAppShortcutEntity;

  private final SharedSQLiteStatement __preparedStmtOfDeleteById;

  public WebAppShortcutDao_Impl(@NonNull final RoomDatabase __db) {
    this.__db = __db;
    this.__insertionAdapterOfWebAppShortcutEntity = new EntityInsertionAdapter<WebAppShortcutEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "INSERT OR REPLACE INTO `webapp_shortcuts` (`id`,`html_path`,`path_scope`,`scope_context`,`title`,`icon_ref`,`icon_cache_path`,`created_at`,`source_session_id`) VALUES (?,?,?,?,?,?,?,?,?)";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final WebAppShortcutEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getHtmlPath());
        statement.bindString(3, entity.getPathScope());
        if (entity.getScopeContext() == null) {
          statement.bindNull(4);
        } else {
          statement.bindString(4, entity.getScopeContext());
        }
        statement.bindString(5, entity.getTitle());
        statement.bindString(6, entity.getIconRef());
        if (entity.getIconCachePath() == null) {
          statement.bindNull(7);
        } else {
          statement.bindString(7, entity.getIconCachePath());
        }
        statement.bindLong(8, entity.getCreatedAt());
        if (entity.getSourceSessionId() == null) {
          statement.bindNull(9);
        } else {
          statement.bindString(9, entity.getSourceSessionId());
        }
      }
    };
    this.__deletionAdapterOfWebAppShortcutEntity = new EntityDeletionOrUpdateAdapter<WebAppShortcutEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "DELETE FROM `webapp_shortcuts` WHERE `id` = ?";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final WebAppShortcutEntity entity) {
        statement.bindString(1, entity.getId());
      }
    };
    this.__updateAdapterOfWebAppShortcutEntity = new EntityDeletionOrUpdateAdapter<WebAppShortcutEntity>(__db) {
      @Override
      @NonNull
      protected String createQuery() {
        return "UPDATE OR ABORT `webapp_shortcuts` SET `id` = ?,`html_path` = ?,`path_scope` = ?,`scope_context` = ?,`title` = ?,`icon_ref` = ?,`icon_cache_path` = ?,`created_at` = ?,`source_session_id` = ? WHERE `id` = ?";
      }

      @Override
      protected void bind(@NonNull final SupportSQLiteStatement statement,
          @NonNull final WebAppShortcutEntity entity) {
        statement.bindString(1, entity.getId());
        statement.bindString(2, entity.getHtmlPath());
        statement.bindString(3, entity.getPathScope());
        if (entity.getScopeContext() == null) {
          statement.bindNull(4);
        } else {
          statement.bindString(4, entity.getScopeContext());
        }
        statement.bindString(5, entity.getTitle());
        statement.bindString(6, entity.getIconRef());
        if (entity.getIconCachePath() == null) {
          statement.bindNull(7);
        } else {
          statement.bindString(7, entity.getIconCachePath());
        }
        statement.bindLong(8, entity.getCreatedAt());
        if (entity.getSourceSessionId() == null) {
          statement.bindNull(9);
        } else {
          statement.bindString(9, entity.getSourceSessionId());
        }
        statement.bindString(10, entity.getId());
      }
    };
    this.__preparedStmtOfDeleteById = new SharedSQLiteStatement(__db) {
      @Override
      @NonNull
      public String createQuery() {
        final String _query = "DELETE FROM webapp_shortcuts WHERE id = ?";
        return _query;
      }
    };
  }

  @Override
  public Object insert(final WebAppShortcutEntity entity,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __insertionAdapterOfWebAppShortcutEntity.insert(entity);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object delete(final WebAppShortcutEntity entity,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __deletionAdapterOfWebAppShortcutEntity.handle(entity);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object update(final WebAppShortcutEntity entity,
      final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        __db.beginTransaction();
        try {
          __updateAdapterOfWebAppShortcutEntity.handle(entity);
          __db.setTransactionSuccessful();
          return Unit.INSTANCE;
        } finally {
          __db.endTransaction();
        }
      }
    }, $completion);
  }

  @Override
  public Object deleteById(final String id, final Continuation<? super Unit> $completion) {
    return CoroutinesRoom.execute(__db, true, new Callable<Unit>() {
      @Override
      @NonNull
      public Unit call() throws Exception {
        final SupportSQLiteStatement _stmt = __preparedStmtOfDeleteById.acquire();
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
          __preparedStmtOfDeleteById.release(_stmt);
        }
      }
    }, $completion);
  }

  @Override
  public Object getById(final String id,
      final Continuation<? super WebAppShortcutEntity> $completion) {
    final String _sql = "SELECT * FROM webapp_shortcuts WHERE id = ? LIMIT 1";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 1);
    int _argIndex = 1;
    _statement.bindString(_argIndex, id);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<WebAppShortcutEntity>() {
      @Override
      @Nullable
      public WebAppShortcutEntity call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfHtmlPath = CursorUtil.getColumnIndexOrThrow(_cursor, "html_path");
          final int _cursorIndexOfPathScope = CursorUtil.getColumnIndexOrThrow(_cursor, "path_scope");
          final int _cursorIndexOfScopeContext = CursorUtil.getColumnIndexOrThrow(_cursor, "scope_context");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfIconRef = CursorUtil.getColumnIndexOrThrow(_cursor, "icon_ref");
          final int _cursorIndexOfIconCachePath = CursorUtil.getColumnIndexOrThrow(_cursor, "icon_cache_path");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfSourceSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "source_session_id");
          final WebAppShortcutEntity _result;
          if (_cursor.moveToFirst()) {
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpHtmlPath;
            _tmpHtmlPath = _cursor.getString(_cursorIndexOfHtmlPath);
            final String _tmpPathScope;
            _tmpPathScope = _cursor.getString(_cursorIndexOfPathScope);
            final String _tmpScopeContext;
            if (_cursor.isNull(_cursorIndexOfScopeContext)) {
              _tmpScopeContext = null;
            } else {
              _tmpScopeContext = _cursor.getString(_cursorIndexOfScopeContext);
            }
            final String _tmpTitle;
            _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            final String _tmpIconRef;
            _tmpIconRef = _cursor.getString(_cursorIndexOfIconRef);
            final String _tmpIconCachePath;
            if (_cursor.isNull(_cursorIndexOfIconCachePath)) {
              _tmpIconCachePath = null;
            } else {
              _tmpIconCachePath = _cursor.getString(_cursorIndexOfIconCachePath);
            }
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpSourceSessionId;
            if (_cursor.isNull(_cursorIndexOfSourceSessionId)) {
              _tmpSourceSessionId = null;
            } else {
              _tmpSourceSessionId = _cursor.getString(_cursorIndexOfSourceSessionId);
            }
            _result = new WebAppShortcutEntity(_tmpId,_tmpHtmlPath,_tmpPathScope,_tmpScopeContext,_tmpTitle,_tmpIconRef,_tmpIconCachePath,_tmpCreatedAt,_tmpSourceSessionId);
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
  public Object getAll(final Continuation<? super List<WebAppShortcutEntity>> $completion) {
    final String _sql = "SELECT * FROM webapp_shortcuts ORDER BY created_at DESC";
    final RoomSQLiteQuery _statement = RoomSQLiteQuery.acquire(_sql, 0);
    final CancellationSignal _cancellationSignal = DBUtil.createCancellationSignal();
    return CoroutinesRoom.execute(__db, false, _cancellationSignal, new Callable<List<WebAppShortcutEntity>>() {
      @Override
      @NonNull
      public List<WebAppShortcutEntity> call() throws Exception {
        final Cursor _cursor = DBUtil.query(__db, _statement, false, null);
        try {
          final int _cursorIndexOfId = CursorUtil.getColumnIndexOrThrow(_cursor, "id");
          final int _cursorIndexOfHtmlPath = CursorUtil.getColumnIndexOrThrow(_cursor, "html_path");
          final int _cursorIndexOfPathScope = CursorUtil.getColumnIndexOrThrow(_cursor, "path_scope");
          final int _cursorIndexOfScopeContext = CursorUtil.getColumnIndexOrThrow(_cursor, "scope_context");
          final int _cursorIndexOfTitle = CursorUtil.getColumnIndexOrThrow(_cursor, "title");
          final int _cursorIndexOfIconRef = CursorUtil.getColumnIndexOrThrow(_cursor, "icon_ref");
          final int _cursorIndexOfIconCachePath = CursorUtil.getColumnIndexOrThrow(_cursor, "icon_cache_path");
          final int _cursorIndexOfCreatedAt = CursorUtil.getColumnIndexOrThrow(_cursor, "created_at");
          final int _cursorIndexOfSourceSessionId = CursorUtil.getColumnIndexOrThrow(_cursor, "source_session_id");
          final List<WebAppShortcutEntity> _result = new ArrayList<WebAppShortcutEntity>(_cursor.getCount());
          while (_cursor.moveToNext()) {
            final WebAppShortcutEntity _item;
            final String _tmpId;
            _tmpId = _cursor.getString(_cursorIndexOfId);
            final String _tmpHtmlPath;
            _tmpHtmlPath = _cursor.getString(_cursorIndexOfHtmlPath);
            final String _tmpPathScope;
            _tmpPathScope = _cursor.getString(_cursorIndexOfPathScope);
            final String _tmpScopeContext;
            if (_cursor.isNull(_cursorIndexOfScopeContext)) {
              _tmpScopeContext = null;
            } else {
              _tmpScopeContext = _cursor.getString(_cursorIndexOfScopeContext);
            }
            final String _tmpTitle;
            _tmpTitle = _cursor.getString(_cursorIndexOfTitle);
            final String _tmpIconRef;
            _tmpIconRef = _cursor.getString(_cursorIndexOfIconRef);
            final String _tmpIconCachePath;
            if (_cursor.isNull(_cursorIndexOfIconCachePath)) {
              _tmpIconCachePath = null;
            } else {
              _tmpIconCachePath = _cursor.getString(_cursorIndexOfIconCachePath);
            }
            final long _tmpCreatedAt;
            _tmpCreatedAt = _cursor.getLong(_cursorIndexOfCreatedAt);
            final String _tmpSourceSessionId;
            if (_cursor.isNull(_cursorIndexOfSourceSessionId)) {
              _tmpSourceSessionId = null;
            } else {
              _tmpSourceSessionId = _cursor.getString(_cursorIndexOfSourceSessionId);
            }
            _item = new WebAppShortcutEntity(_tmpId,_tmpHtmlPath,_tmpPathScope,_tmpScopeContext,_tmpTitle,_tmpIconRef,_tmpIconCachePath,_tmpCreatedAt,_tmpSourceSessionId);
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
