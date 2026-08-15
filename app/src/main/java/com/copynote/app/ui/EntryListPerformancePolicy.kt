package com.copynote.app.ui

internal const val SEARCH_DEBOUNCE_MILLIS = 250L
internal const val PREFETCH_DISTANCE = 10

internal object SearchCopy {
    const val searchLabel = "Search account number or username"
}

internal fun shouldPrefetchNextPage(
    lastVisibleIndex: Int,
    rowCount: Int,
    hasNext: Boolean,
    isLoading: Boolean,
): Boolean =
    hasNext && !isLoading && rowCount > 0 && lastVisibleIndex >= rowCount - PREFETCH_DISTANCE
