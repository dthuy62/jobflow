package me.dthuy.jobflow.core.common

/**
 * Turns one error into another. Mappers chain: a source's mapper handles what only it knows and hands the rest to a
 * more general one, ending at [CoreErrorMapper]. Use one as `Either.catch(onError = ApiErrorMapper::map) { ... }`.
 */
fun interface ErrorMapper<in From, out To> {
    fun map(error: From): To
}
