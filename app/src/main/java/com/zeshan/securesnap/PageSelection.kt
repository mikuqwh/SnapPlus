package com.zeshan.securesnap

internal fun togglePage(selected: Set<String>, page: Set<String>): Set<String> =
    if (selected.containsAll(page)) selected - page else selected + page
