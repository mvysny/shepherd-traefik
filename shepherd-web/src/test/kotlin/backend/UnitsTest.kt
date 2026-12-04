package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.Test
import kotlin.test.expect

class UnitsTest {
    @Test fun formatMb() {
        expect("0 MB") { formatMb(0) }
        expect("256 MB") { formatMb(256) }
        expect("1023 MB") { formatMb(1023) }
        expect("1 GB") { formatMb(1024) }
        expect("1.5 GB") { formatMb(1536) }
        expect("3 GB") { formatMb(3025) }
        expect("6 GB") { formatMb(6144) }
        expect("9.5 GB") { formatMb(9728) }
        expect("10 GB") { formatMb(10_200) }
        expect("75 GB") { formatMb(76_800) }
        expect("1.2 TB") { formatMb(1_258_291) }
        expect("2 TB") { formatMb(2L * 1024 * 1024) }
    }

    @Test fun formatMbOf() {
        expect("128 of 256 MB") { formatMbOf(128, 256) }
        expect("768 MB of 6 GB") { formatMbOf(768, 6144) }
        expect("3.2 of 7.5 GB") { formatMbOf(3277, 7680) }
        expect("0 of 0 MB") { formatMbOf(0, 0) }
    }

    @Test fun formatCores() {
        expect("1 core") { formatCores(1f) }
        expect("4 cores") { formatCores(4f) }
        expect("0.5 cores") { formatCores(0.5f) }
        expect("0 cores") { formatCores(0.0016f) }
        expect("0.1 cores") { formatCores(0.07f) }
        expect("10 cores") { formatCores(10f) }
    }

    @Test fun formatCoresOf() {
        expect("0.5 of 1 core") { formatCoresOf(0.5f, 1f) }
        expect("1.3 of 2 cores") { formatCoresOf(1.25f, 2f) }
        expect("0 of 1 core") { formatCoresOf(0f, 1f) }
    }
}
