package com.postpole.dozelog.data.db

/**
 * Marks a DAO `@Query` SELECT that deliberately returns soft-deleted rows. Every other SELECT must
 * contain `deleted = 0`. Only the purge job and the future backup writer may use it.
 */
@Retention(AnnotationRetention.SOURCE)
@Target(AnnotationTarget.FUNCTION)
annotation class IncludesDeleted
