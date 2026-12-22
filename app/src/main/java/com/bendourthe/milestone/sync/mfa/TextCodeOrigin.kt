package com.bendourthe.milestone.sync.mfa

/**
 * The programs MileStone is signing in to right now, during its own refreshes (owner rule 2026-12-21: say a code text
 * came from MileStone only when MileStone's refresh triggered it, never otherwise). In memory only: a sign-in counts
 * from its start to its end, and nothing is kept once it ends.
 *
 * Owner report 2026-12-21: an earlier rule judged every code text, and labeled a code from the owner's own computer
 * sign-in as MileStone's. Texts outside MileStone's own sign-ins are no longer looked at.
 */
class SignInActivity {
    private val active = mutableMapOf<String, Int>()

    /** A MileStone refresh started signing in to [programId]. */
    @Synchronized fun begin(programId: String) {
        active[programId] = (active[programId] ?: 0) + 1
    }

    /** One sign-in begun with [begin] ended. */
    @Synchronized fun end(programId: String) {
        val left = (active[programId] ?: 0) - 1
        if (left > 0) active[programId] = left else active.remove(programId)
    }

    /** The programs MileStone is signing in to now; empty outside its own sign-ins. */
    @Synchronized fun signingIn(): Set<String> = active.keys.toSet()
}

/** A program a code text can name: its id, the name shown to the owner, and the words its texts use. */
data class TextCodeProgram(val id: String, val name: String, val keywords: Set<String>)

/**
 * The programs among [signingIn] that a code text names. Empty when MileStone is not signing in to any program, so a
 * text outside its own refresh is never matched; the text itself is never kept.
 */
fun mileStoneCodeText(body: String, signingIn: Collection<TextCodeProgram>): List<TextCodeProgram> {
    if (signingIn.isEmpty() || OneTimeCodeParser.extract(body) == null) return emptyList()
    return signingIn.filter { program -> program.keywords.any { OneTimeCodeInbox.namesKeyword(body, it) } }
}
