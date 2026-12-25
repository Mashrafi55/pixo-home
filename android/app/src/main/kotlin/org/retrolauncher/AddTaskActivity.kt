package org.retrolauncher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Receives text shared from any other app ("Share" in a notes or reminder app)
 * and keeps its first line as a task. It shows nothing and closes at once.
 * The text comes from outside, so it is only ever stored as plain text,
 * cut to one short line, and the list has a fixed maximum length.
 */
class AddTaskActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = if (intent?.action == Intent.ACTION_SEND && intent?.type == "text/plain") {
            try {
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
            } catch (e: RuntimeException) {
                null
            }
        } else null
        val prefs = Prefs(this)
        val before = Logic.parseTasks(prefs.text("tasks"))
        val after = Logic.addTask(before, shared)
        if (after.size > before.size) prefs.put("tasks", Logic.formatTasks(after))
        Toast.makeText(this, if (after.size > before.size) R.string.task_added else R.string.task_not_added, Toast.LENGTH_SHORT).show()
        finish()
    }
}
