package com.tdd.bookyourslot.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** Lists come in pages (?page=0&size=20; sizes and JSON format in application.yml). */
final class Paging {

    private Paging() {
    }

    /** Each list has a fixed order in its query; a client's ?sort= is ignored rather than sorting on any column. */
    static Pageable withoutSort(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
    }
}
