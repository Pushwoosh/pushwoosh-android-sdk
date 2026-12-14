package com.pushwoosh.repository;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.Nullable;

import com.pushwoosh.inapp.view.strategy.model.ResourceWrapper;
import com.pushwoosh.internal.utils.PWLog;
import com.pushwoosh.notification.PushBundleDataProvider;
import com.pushwoosh.notification.PushMessage;

/**
 * Stores Rich Media for deferred display when app receives silent push while in background.
 * Content is retrieved and shown when app moves to foreground.
 */
public class SilentRichMediaStorageImpl extends SQLiteOpenHelper implements SilentRichMediaStorage {
    private static final String TAG = "SilentRichMediaStorageImpl";
    private static final String DB_NAME = "silentRichMediaStorage.db";
    private static final int VERSION = 2;

    private static final String TABLE_RESOURCES = "resources";

    private static class Column {
        static final String RICH_MEDIA = "richMedia";
        static final String SOUND = "sound";
        static final String MESSAGE_HASH = "messageHash";
    }

    private final Object mutex = new Object();

    public SilentRichMediaStorageImpl(Context context) {
        super(context, DB_NAME, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createResourcesTable(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion >= 2) {
            return;
        }
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_RESOURCES);
        createResourcesTable(db);
    }

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        if (db.isReadOnly() || hasMessageHashColumn(db)) {
            return;
        }
        db.execSQL("ALTER TABLE " + TABLE_RESOURCES + " ADD COLUMN " + Column.MESSAGE_HASH + " TEXT");
    }

    private boolean hasMessageHashColumn(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(" + TABLE_RESOURCES + ")", null)) {
            int nameIndex = cursor.getColumnIndexOrThrow("name");
            while (cursor.moveToNext()) {
                if (Column.MESSAGE_HASH.equals(cursor.getString(nameIndex))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void createResourcesTable(SQLiteDatabase db) {
        String createLocalNotificationTable =
                String.format("create table %s (", TABLE_RESOURCES) + String.format("%s TEXT , ", Column.RICH_MEDIA)
                        + String.format("%s TEXT , ", Column.SOUND)
                        + String.format("%s TEXT ", Column.MESSAGE_HASH)
                        + ");";
        db.execSQL(createLocalNotificationTable);
    }

    /**
     * Stores Rich Media for later display. Replaces any previously stored content.
     */
    @Override
    public void replaceResource(PushMessage pushMessage) {
        synchronized (mutex) {
            String richMedia = PushBundleDataProvider.getRichMedia(pushMessage.toBundle());
            String sound = pushMessage.getSound();
            String messageHash = pushMessage.getPushHash();
            try (SQLiteDatabase db = getWritableDatabase()) {
                ContentValues cv = getResourceContentValues(richMedia, sound, messageHash);
                long insert = db.insertWithOnConflict(TABLE_RESOURCES, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                if (insert == -1) {
                    PWLog.warn(TAG, "Rich media " + richMedia + " was not stored.");
                }
            } catch (Exception e) {
                PWLog.error("Can't cache richMedia resource: " + richMedia, e);
            }
        }
    }

    @Nullable @Override
    public ResourceWrapper getResourceWrapper() {
        ResourceWrapper resourceWrapper = null;
        synchronized (mutex) {
            try (SQLiteDatabase db = getWritableDatabase()) {
                try (Cursor cursor = db.query(TABLE_RESOURCES, null, null, null, null, null, null)) {
                    if (cursor.moveToLast()) {
                        resourceWrapper = getResourceWrapper(cursor);
                    }
                    if (!cursor.isClosed()) {
                        cursor.close();
                    }
                }
                db.execSQL("delete from " + TABLE_RESOURCES);
            } catch (Exception e) {
                PWLog.error("Can't get cached resources: ", e);
            }
        }

        return resourceWrapper;
    }

    private ContentValues getResourceContentValues(String richMedia, String sound, String messageHash) {
        ContentValues values = new ContentValues();
        values.put(Column.RICH_MEDIA, richMedia);
        values.put(Column.SOUND, sound);
        values.put(Column.MESSAGE_HASH, messageHash);

        return values;
    }

    private ResourceWrapper getResourceWrapper(Cursor cursor) {
        String richMedia = cursor.getString(cursor.getColumnIndexOrThrow(Column.RICH_MEDIA));
        String sound = cursor.getString(cursor.getColumnIndexOrThrow(Column.SOUND));
        String messageHash = cursor.getString(cursor.getColumnIndexOrThrow(Column.MESSAGE_HASH));

        return new ResourceWrapper.Builder()
                .setRichMedia(richMedia, messageHash)
                .setSound(sound)
                .setLockScreen(false)
                .build();
    }
}
