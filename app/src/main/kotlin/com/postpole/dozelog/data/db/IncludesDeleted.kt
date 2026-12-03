package com.postpole.dozelog.data.db

/**
 * Marks a DAO query that deliberately reads soft-deleted rows (`deleted = 1`). Every other DAO
 * SELECT must filter `deleted = 0`. Only the repositories' own write paths, the purge job and the
 * future backup writer use it.
 */
@Retention(AnnotationRetention.SOURCE)
@Target(AnnotationTarget.FUNCTION)
annotation class IncludesDeleted
