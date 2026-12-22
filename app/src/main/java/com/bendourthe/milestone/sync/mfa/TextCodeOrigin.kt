package com.bendourthe.milestone.sync.mfa

import android.content.Context
import android.content.SharedPreferences

/**
 * When MileStone last signed in to each program, so a code text can be told apart from one MileStone did not cause
 * (owner request 2026-12-21: know at any time whether a program's code text came from MileStone). Keeps program ids
 * and times only, never a code or a message.
 */
class SignInActivity(private val store: Store, private val clock: () -> Long = System::currentTimeMillis) {
    /** Where the last-activity times live; [prefs] keeps them across the process that reads a later text. */
    interface Store {
        fun get(programId: String): Long?
        fun put(programId: String, epochMs: Long)
    }

    private val active = mutableMapOf<String, Int>()

    /** MileStone started signing in to [programId]: typed its password, expects its code, or opened its window. */
    @Synchronized fun begin(programId: String) {
        active[programId] = (active[programId] ?: 0) + 1
        store.put(programId, clock())
    }

    /** One sign-in begun with [begin] ended; the [WINDOW_MS] after it still count as MileStone's. */
    @Synchronized fun end(programId: String) {
        val left = (active[programId] ?: 0) - 1
        if (left > 0) active[programId] = left else active.remove(programId)
        store.put(programId, clock())
    }

    /** Whether MileStone is signing in to [programId] now or stopped at most [WINDOW_MS] ago. */
    @Synchronized fun byMileStone(programId: String): Boolean {
        if (programId in active) return true
        val last = store.get(programId) ?: return false
        return clock() - last in 0..WINDOW_MS
    }

    companion object {
        /** A program's code text arrives within seconds; 10 minutes covers a slow carrier without covering the next day. */
        const val WINDOW_MS = 10 * 60_000L

        fun prefs(context: Context): SignInActivity {
            val prefs: SharedPreferences = context.getSharedPreferences("sign_in_activity", Context.MODE_PRIVATE)
            return SignInActivity(object : Store {
                override fun get(programId: String) = prefs.getLong(programId, -1L).takeIf { it >= 0 }
                override fun put(programId: String, epochMs: Long) { prefs.edit().putLong(programId, epochMs).apply() }
            })
        }
    }
}

/** A program a code text can name: its id, the name shown to the owner, and the words its texts use. */
data class TextCodeProgram(val id: String, val name: String, val keywords: Set<String>)

/** One code text's origin for one program; built from the text in memory, which is then dropped. */
data class TextCodeOrigin(val program: TextCodeProgram, val byMileStone: Boolean)

/**
 * Which of [programs] a text is a sign-in code from, and whether MileStone caused it. A text counts only when it reads
 * as a code ([OneTimeCodeParser]) and names a program as a whole word; the text itself is never kept.
 */
fun textCodeOrigins(body: String, programs: Collection<TextCodeProgram>, activity: SignInActivity): List<TextCodeOrigin> {
    if (OneTimeCodeParser.extract(body) == null) return emptyList()
    return programs.filter { program -> program.keywords.any { OneTimeCodeInbox.namesKeyword(body, it) } }
        .map { TextCodeOrigin(it, activity.byMileStone(it.id)) }
}
