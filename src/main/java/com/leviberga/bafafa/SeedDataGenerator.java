package com.leviberga.bafafa;

import org.bson.types.ObjectId;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

final class SeedDataGenerator {
    private static final String[] FIRST = {
            "Ana", "Maria", "João", "Pedro", "Lucas", "Mariana", "Luiza", "Rafael", "Beatriz", "Gabriel",
            "Camila", "Paulo", "Fernanda", "Bruno", "Letícia", "Thiago", "Larissa", "André", "Carolina", "Igor"
    };
    private static final String[] LAST = {
            "Silva", "Santos", "Oliveira", "Souza", "Costa", "Pereira", "Rodrigues", "Almeida",
            "Lima", "Ferreira", "Ribeiro", "Carvalho", "Mendes", "Cardoso", "Martins", "Barbosa"
    };
    private static final int[] COHORTS = {2000, 1000, 500, 200, 50, 10};
    private final Random random;
    private final Instant reference;
    private final int size;
    private final double[] cumulative;
    private final long objectIdPrefix;
    private long sequence;

    SeedDataGenerator(long seed, int size, Instant reference) {
        this.random = new Random(seed);
        this.reference = reference.truncatedTo(ChronoUnit.SECONDS);
        this.size = size;
        this.objectIdPrefix = random.nextLong();
        this.cumulative = new double[size];
        double sum = 0;
        for (int i = 0; i < size; i++) {
            sum += 1.0 / Math.pow(i + 1, 1.1);
            cumulative[i] = sum;
        }
    }

    List<User> users(long seed) {
        List<User> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String handle = "seed_" + i;
            UUID id = UUID.nameUUIDFromBytes(("bafafa-seed:" + seed + ":" + i).getBytes(StandardCharsets.UTF_8));
            result.add(new User(id, handle, FIRST[random.nextInt(FIRST.length)] + " "
                    + LAST[random.nextInt(LAST.length)]));
        }
        return result;
    }

    Set<Integer> follows(int follower) {
        int group = follower % 100;
        // Coortes exatas (1% cada) para a curva de latência por contas seguidas.
        int desired = group < COHORTS.length ? COHORTS[group]
                : group < 8 ? 1500 + random.nextInt(301)
                : group < 12 ? 450 + random.nextInt(101)
                : 10 + random.nextInt(41);
        int count = Math.min(size - 1, desired);
        Set<Integer> selected = new HashSet<>();
        while (selected.size() < count) {
            int person = random.nextBoolean() ? random.nextInt(size) : weighted();
            if (person != follower) {
                selected.add(person);
            }
        }
        return selected;
    }

    int weighted() {
        double value = random.nextDouble() * cumulative[size - 1];
        int index = Arrays.binarySearch(cumulative, value);
        return index >= 0 ? index : -index - 1;
    }

    int nextInt(int bound) {
        return random.nextInt(bound);
    }

    Instant postTime() {
        return reference.minusSeconds(random.nextLong(90L * 24 * 60 * 60));
    }

    Instant interactionTime(Instant created) {
        long seconds = ChronoUnit.SECONDS.between(created, reference);
        return created.plusSeconds(seconds == 0 ? 0 : random.nextLong(seconds + 1));
    }

    ObjectId objectId(Instant created) {
        long seconds = created.getEpochSecond();
        if (seconds < 0 || seconds > 0xffff_ffffL) {
            throw new IllegalArgumentException("Data fora do intervalo suportado por ObjectId");
        }
        byte[] bytes = new byte[12];
        ByteBuffer.wrap(bytes).putInt((int) seconds).putLong(objectIdPrefix ^ sequence++);
        return new ObjectId(bytes);
    }

    record User(UUID id, String handle, String name) {
    }
}
