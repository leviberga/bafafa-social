package com.leviberga.bafafa;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeedDataGeneratorTest {
    @Test
    void defaultPopulationHasLongTailAndDeterministicFollowers() {
        int[] first = followers(42);
        int[] second = followers(42);
        assertArrayEquals(first, second);
        Arrays.sort(first);
        assertTrue(first[2500] >= 20, "mediana de seguidores precisa atingir dezenas");
        assertTrue(first[4999] >= 1000, "contas populares precisam ter milhares de seguidores");
        assertTrue(first[4950] > first[2500] * 2, "a cauda precisa ser significativamente mais popular");
    }

    @Test
    void idsCarryTimestampAndAreUnique() {
        var generator = new SeedDataGenerator(42, 50, Instant.parse("2026-06-01T00:00:00Z"));
        Instant first = Instant.parse("2026-03-01T00:00:00Z");
        Instant second = first.plusSeconds(5);
        var a = generator.objectId(first);
        var b = generator.objectId(first);
        var c = generator.objectId(second);
        assertEquals(3, new HashSet<>(java.util.List.of(a, b, c)).size());
        assertTrue(a.compareTo(c) < 0 && b.compareTo(c) < 0);
        assertEquals(first.getEpochSecond(), a.getTimestamp());
    }

    private static int[] followers(long seed) {
        int size = 5000;
        var generator = new SeedDataGenerator(seed, size, Instant.parse("2026-06-01T00:00:00Z"));
        generator.users(seed);
        int[] counts = new int[size];
        int small = 0;
        int medium = 0;
        int large = 0;
        var exact = new HashSet<Integer>();
        for (int user = 0; user < size; user++) {
            var targets = generator.follows(user);
            assertTrue(targets.size() >= 10 && targets.size() <= 2000);
            assertTrue(!targets.contains(user));
            exact.add(targets.size());
            if (targets.size() <= 50) small++;
            if (targets.size() >= 450 && targets.size() <= 550) medium++;
            if (targets.size() >= 1500) large++;
            for (int target : targets) {
                counts[target]++;
            }
        }
        assertTrue(small > 0 && medium > 0 && large > 0);
        assertTrue(exact.containsAll(java.util.List.of(10, 50, 200, 500, 1000, 2000)));
        return counts;
    }
}
