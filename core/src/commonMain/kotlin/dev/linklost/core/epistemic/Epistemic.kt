package dev.linklost.core.epistemic

/**
 * A telemetry value together with how much the operator can trust it.
 * Every telemetry surface in the UI takes one of these, never a bare value.
 *
 * [lastSeenAtMs] is the sim time the backing observation was *measured* (not received),
 * or null when nothing has ever been observed.
 */
sealed interface Epistemic<out T> {
    val lastSeenAtMs: Long?

    /** Measured less than [EpistemicPolicy.VERIFIED_MAX_AGE_MS] ago. */
    data class Verified<out T>(
        val value: T,
        override val lastSeenAtMs: Long,
    ) : Epistemic<T>

    /** Old enough that it may no longer be true, but still the latest we have. */
    data class Stale<out T>(
        val value: T,
        override val lastSeenAtMs: Long,
    ) : Epistemic<T>

    /** Estimated rather than measured; [uncertaintyM] is the 1-sigma-ish error radius in metres. */
    data class Extrapolated<out T>(
        val value: T,
        override val lastSeenAtMs: Long,
        val uncertaintyM: Double,
    ) : Epistemic<T>

    /** Too old to act on. [lastKnown] is kept only so the UI can show where it was. */
    data class Lost<out T>(
        val lastKnown: T?,
        override val lastSeenAtMs: Long?,
    ) : Epistemic<T>
}

enum class EpistemicKind { Verified, Stale, Extrapolated, Lost }

val Epistemic<*>.kind: EpistemicKind
    get() =
        when (this) {
            is Epistemic.Verified -> EpistemicKind.Verified
            is Epistemic.Stale -> EpistemicKind.Stale
            is Epistemic.Extrapolated -> EpistemicKind.Extrapolated
            is Epistemic.Lost -> EpistemicKind.Lost
        }

/** The best available value, including the last known value of a [Epistemic.Lost] reading. */
val <T> Epistemic<T>.bestValue: T?
    get() =
        when (this) {
            is Epistemic.Verified -> value
            is Epistemic.Stale -> value
            is Epistemic.Extrapolated -> value
            is Epistemic.Lost -> lastKnown
        }

/** Age of the backing observation at [nowMs], or null if never observed. */
fun Epistemic<*>.ageMs(nowMs: Long): Long? = lastSeenAtMs?.let { nowMs - it }

/** Maps an epistemic value's payload while keeping its trust level and timestamps. */
fun <T, R> Epistemic<T>.map(transform: (T) -> R): Epistemic<R> =
    when (this) {
        is Epistemic.Verified -> Epistemic.Verified(transform(value), lastSeenAtMs)
        is Epistemic.Stale -> Epistemic.Stale(transform(value), lastSeenAtMs)
        is Epistemic.Extrapolated -> Epistemic.Extrapolated(transform(value), lastSeenAtMs, uncertaintyM)
        is Epistemic.Lost -> Epistemic.Lost(lastKnown?.let(transform), lastSeenAtMs)
    }
