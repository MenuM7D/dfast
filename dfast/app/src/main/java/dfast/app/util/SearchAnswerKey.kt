package dfast.app.util

/**
 * The identity of one platform's own search answer.
 *
 * A platform switch carries the words in the field and nothing else: the destination runs its own search through its
 * own engine, and an answer is only ever read back under the platform, chip and words that produced it. Two platforms
 * can therefore never share, merge or borrow an answer, however identical the words are.
 */
object SearchAnswerKey {
    fun of(engine: String, chip: String, query: String): String = engine + "|" + chip + "|" + query.trim()
}
