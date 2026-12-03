package org.duofold.live

import android.content.ContentProvider
import android.content.ContentValues
import android.content.SharedPreferences
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/** Read-only state for cooperating launchers (Folio): is the Duo Fold Live animation enabled?
 *
 * Authority `${applicationId}.state`, URI `content://<authority>/state`, one row with
 * `enabled` (1/0) and `api` (protocol version). It exposes nothing else: no settings, no content.
 * A launcher that sees `enabled=1` pauses its own fold animation and its "stay awake" helper
 * activity, which otherwise compete with Duo Fold Live during the fold (2026-12-02 analysis:
 * Folio's FoldBridgeActivity caused "Focused primary Home pending" aborts and COMPETING_TASK
 * capture rejections). Observers are notified when the setting changes in this process. */
class DuoStateProvider : ContentProvider() {
 private var prefs: SharedPreferences? = null
 private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
  if (key == "enabled") context?.contentResolver?.notifyChange(uri(), null)
 }

 private fun uri(): Uri = Uri.parse("content://${context!!.packageName}.state/state")

 override fun onCreate(): Boolean {
  // Lazily: ContentProvider.onCreate runs before Application.onCreate, keep it trivial.
  return true
 }

 private fun preferences(): SharedPreferences {
  prefs?.let { return it }
  val p = context!!.getSharedPreferences("standalone", 0)
  p.registerOnSharedPreferenceChangeListener(listener)
  prefs = p
  return p
 }

 override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
  val enabled = preferences().getBoolean("enabled", false)
  return MatrixCursor(arrayOf("enabled", "api"), 1).apply {
   addRow(arrayOf<Any>(if (enabled) 1 else 0, API))
   setNotificationUri(context!!.contentResolver, uri())
  }
 }

 override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.org.duofold.live.state"
 override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read-only")
 override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")
 override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")

 companion object { const val API = 1 }
}
