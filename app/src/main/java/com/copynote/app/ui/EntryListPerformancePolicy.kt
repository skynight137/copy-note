package com.copynote.app.ui

internal const val SEARCH_DEBOUNCE_MILLIS = 250L
internal const val PREFETCH_DISTANCE = 10

internal object SearchCopy {
    const val searchLabel = "Search..."
}

internal fun isWithinPrefetchBoundary(
    lastVisibleIndex: Int,
    rowCount: Int,
): Boolean = rowCount > 0 && lastVisibleIndex >= (rowCount - PREFETCH_DISTANCE).coerceAtLeast(0)

internal fun shouldPrefetchNextPage(
    lastVisibleIndex: Int,
    rowCount: Int,
    hasNext: Boolean,
    isLoading: Boolean,
): Boolean =
    hasNext &&
        !isLoading &&
        isWithinPrefetchBoundary(
            lastVisibleIndex = lastVisibleIndex,
            rowCount = rowCount,
        )
