package com.yanhh3d.tv;

import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.model.ServerOption;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class ServerSelectionTest {

    @Test
    public void serverOption_identifiesV2AcrossTypesAndLabels() {
        assertTrue(new ServerOption("vip4ktm_v2", "Thuyết minh 4K V2").v2);
        assertTrue(new ServerOption("vip4k_v2", "VIETSUB 4K V2").v2);
        assertTrue(new ServerOption("pro_tm", "Thuyết minh 1080 V2").v2);
        assertTrue(new ServerOption("pro", "VIETSUB 1080 V2").v2);
        assertTrue(new ServerOption("custom_mirror", "Server mới V2").v2);
        assertTrue(new ServerOption("custom_v2", "Server khác").v2);

        assertFalse(new ServerOption("vip4ktm", "Thuyết minh 4K V1").v2);
        assertFalse(new ServerOption("vip4k", "VIETSUB 4K V1").v2);
        assertFalse(new ServerOption("tiktm", "Thuyết minh 1080 V1").v2);
        assertFalse(new ServerOption("tiktik", "VIETSUB 1080 V1").v2);
        assertFalse(new ServerOption("custom", "Server V20").v2);
    }

    @Test
    public void candidateOrder_prioritizesAllV2BeforeV1WithinSameLanguage() {
        List<ServerOption> ordered = YanParser.buildCandidateServerOrder(
                YanParser.DEFAULT_SERVERS,
                "vip4ktm_v2",
                true,
                true
        );
        assertEquals(8, ordered.size());
        assertEquals("vip4ktm_v2", ordered.get(0).type);
        assertEquals("pro_tm", ordered.get(1).type);
        assertEquals("vip4ktm", ordered.get(2).type);
        assertEquals("tiktm", ordered.get(3).type);
        assertEquals("vip4k_v2", ordered.get(4).type);
        assertEquals("pro", ordered.get(5).type);
        assertEquals("vip4k", ordered.get(6).type);
        assertEquals("tiktik", ordered.get(7).type);
    }

    @Test
    public void candidateOrder_prioritizesVietsubV2BeforeV1WhenSelected() {
        List<ServerOption> ordered = YanParser.buildCandidateServerOrder(
                YanParser.DEFAULT_SERVERS,
                "vip4k_v2",
                false,
                true
        );
        assertEquals("vip4k_v2", ordered.get(0).type);
        assertFalse(ordered.get(0).dubbed);
        assertTrue(ordered.get(0).ultraHd);
        assertEquals("pro", ordered.get(1).type);
        assertEquals("vip4k", ordered.get(2).type);
        assertEquals("tiktik", ordered.get(3).type);
    }

    @Test
    public void candidateOrder_handlesNullOrEmptyAvailableList() {
        List<ServerOption> ordered = YanParser.buildCandidateServerOrder(null, "", true, false);
        assertEquals(YanParser.DEFAULT_SERVERS.size(), ordered.size());
        assertEquals("pro_tm", ordered.get(0).type);
        assertEquals("vip4ktm_v2", ordered.get(1).type);
        assertEquals("tiktm", ordered.get(2).type);
    }

    @Test
    public void candidateOrder_respectsRestrictedAvailableServersWithoutInjectingDefaults() {
        List<ServerOption> restricted = java.util.Arrays.asList(
                new ServerOption("tiktik", "VIETSUB 1080 V1"),
                new ServerOption("pro", "VIETSUB 1080 V2")
        );
        List<ServerOption> ordered = YanParser.buildCandidateServerOrder(restricted, "vip4ktm_v2", true, true);
        assertEquals(2, ordered.size());
        assertEquals("pro", ordered.get(0).type);
        assertEquals("tiktik", ordered.get(1).type);
    }

    @Test
    public void remainingCandidateOrder_failsOverAcrossDubbedV2ThenV1ThenVietsub() {
        java.util.Set<String> excluded = new java.util.HashSet<>();
        List<ServerOption> step1 = YanParser.buildRemainingCandidateOrder(
                YanParser.DEFAULT_SERVERS, "vip4ktm_v2", true, true, excluded);
        assertEquals(8, step1.size());
        assertEquals("vip4ktm_v2", step1.get(0).type);

        // First server fails -> prefer 1080 V2 (pro_tm) before 4K V1 (vip4ktm)
        excluded.add("vip4ktm_v2");
        List<ServerOption> step2 = YanParser.buildRemainingCandidateOrder(
                YanParser.DEFAULT_SERVERS, "vip4ktm_v2", true, true, excluded);
        assertEquals("pro_tm", step2.get(0).type);
        assertEquals("vip4ktm", step2.get(1).type);

        // Second fails -> vip4ktm -> tiktm
        excluded.add("pro_tm");
        List<ServerOption> step3 = YanParser.buildRemainingCandidateOrder(
                YanParser.DEFAULT_SERVERS, "vip4ktm_v2", true, true, excluded);
        assertEquals("vip4ktm", step3.get(0).type);
        assertEquals("tiktm", step3.get(1).type);
    }

    @Test
    public void remainingCandidateOrder_includesDefaultFallbacksAndTerminatesWhenExhausted() {
        List<ServerOption> restricted = java.util.Collections.singletonList(
                new ServerOption("vip4ktm_v2", "Thuyết minh 4K V2")
        );
        java.util.Set<String> excluded = new java.util.HashSet<>();
        excluded.add("vip4ktm_v2");

        List<ServerOption> remaining = YanParser.buildRemainingCandidateOrder(
                restricted, "vip4ktm_v2", true, true, excluded);
        assertFalse(remaining.isEmpty());
        assertEquals("pro_tm", remaining.get(0).type);
        for (ServerOption s : remaining) {
            assertNotEquals("vip4ktm_v2", s.type);
            excluded.add(s.type);
        }

        List<ServerOption> exhausted = YanParser.buildRemainingCandidateOrder(
                restricted, "vip4ktm_v2", true, true, excluded);
        assertTrue(exhausted.isEmpty());
    }

    @Test
    public void manualServerFailure_doesNotBounceBackToPriorFailedPreferredServer() {
        java.util.Set<String> failedForEp = new java.util.HashSet<>();
        // Default Thuyết minh 4K V2 fails first
        failedForEp.add("vip4ktm_v2");
        // User manually switches to vip4k_v2, which also fails
        failedForEp.add("vip4k_v2");

        // Failover uses global preference (vip4ktm_v2, dubbed=true, 4k=true) while preserving failedForEp
        List<ServerOption> nextAfterManualFail = YanParser.buildRemainingCandidateOrder(
                YanParser.DEFAULT_SERVERS, "vip4ktm_v2", true, true, failedForEp);
        assertFalse(nextAfterManualFail.isEmpty());
        assertEquals("pro_tm", nextAfterManualFail.get(0).type);
        for (ServerOption s : nextAfterManualFail) {
            assertNotEquals("vip4ktm_v2", s.type);
            assertNotEquals("vip4k_v2", s.type);
        }
    }

    @Test
    public void findLowerBandwidthFallback_prefersSameLanguage1080pV2OverV1() {
        java.util.Set<String> excluded = new java.util.HashSet<>();

        ServerOption tm1 = YanParser.findLowerBandwidthFallback(
                YanParser.DEFAULT_SERVERS, "vip4ktm_v2", true, excluded);
        assertNotNull(tm1);
        assertEquals("pro_tm", tm1.type);

        ServerOption tmFromV1 = YanParser.findLowerBandwidthFallback(
                YanParser.DEFAULT_SERVERS, "vip4ktm", true, excluded);
        assertNotNull(tmFromV1);
        assertEquals("pro_tm", tmFromV1.type);

        excluded.add("pro_tm");
        ServerOption tm2 = YanParser.findLowerBandwidthFallback(
                YanParser.DEFAULT_SERVERS, "vip4ktm_v2", true, excluded);
        assertNotNull(tm2);
        assertEquals("tiktm", tm2.type);

        // Even when global preferDubbed is true, downgrading VietSub 4K must stay VietSub 1080p V2 first
        ServerOption sub1 = YanParser.findLowerBandwidthFallback(
                YanParser.DEFAULT_SERVERS, "vip4k_v2", true, new java.util.HashSet<>());
        assertNotNull(sub1);
        assertEquals("pro", sub1.type);

        java.util.Set<String> subExcluded = new java.util.HashSet<>();
        subExcluded.add("pro");
        ServerOption sub2 = YanParser.findLowerBandwidthFallback(
                YanParser.DEFAULT_SERVERS, "vip4k", true, subExcluded);
        assertNotNull(sub2);
        assertEquals("tiktik", sub2.type);
    }

    @Test
    public void findLowerBandwidthFallback_neverReturnsAnother4kOrDowngradesFrom1080p() {
        List<ServerOption> only4kServers = java.util.Arrays.asList(
                new ServerOption("vip4ktm_v2", "Thuyết minh 4K V2"),
                new ServerOption("vip4ktm", "Thuyết minh 4K V1")
        );
        assertNull(YanParser.findLowerBandwidthFallback(only4kServers, "vip4ktm_v2", true, null));

        assertNull(YanParser.findLowerBandwidthFallback(YanParser.DEFAULT_SERVERS, "pro_tm", true, null));
        assertNull(YanParser.findLowerBandwidthFallback(YanParser.DEFAULT_SERVERS, "pro", false, null));
        assertNull(YanParser.findLowerBandwidthFallback(YanParser.DEFAULT_SERVERS, "tiktm", true, null));
        assertNull(YanParser.findLowerBandwidthFallback(YanParser.DEFAULT_SERVERS, "tiktik", false, null));
        assertNull(YanParser.findLowerBandwidthFallback(YanParser.DEFAULT_SERVERS, "", true, null));
        assertNull(YanParser.findLowerBandwidthFallback(YanParser.DEFAULT_SERVERS, null, true, null));
    }
}
