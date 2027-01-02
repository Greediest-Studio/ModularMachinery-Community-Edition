package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.recipe.RecipeStack;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.annotation.Nullable;

public final class EnvironmentRequirementStack implements RecipeStack<EnvironmentRequirementStack> {
    public enum Kind {
        ALTITUDE("altitude"),
        BIOME("biomes"),
        DIMENSION("dimensions"),
        MOON_PHASE("moonphase"),
        TIME("time"),
        WEATHER("weather");

        public final String failureSuffix;

        Kind(String failureSuffix) {
            this.failureSuffix = failureSuffix;
        }
    }

    public enum Weather {
        SUNNY,
        RAINING,
        SNOWING,
        THUNDERING;

        public static Weather parse(String raw) {
            Objects.requireNonNull(raw, "weather");
            return Weather.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        }
    }

    public interface Sensor {
        int dimension();

        @Nullable
        String biomeRegistryName();

        int altitude();

        long worldTime();

        boolean isDaytime();

        int moonPhase();

        boolean isRaining();

        boolean isThundering();

        boolean canSnowAt();
    }

    public final Kind kind;
    public final int begin;
    public final int end;
    public final int[] intValues;
    public final List<String> biomes;

    @Nullable
    public final String biomeType;

    @Nullable
    public final Weather weather;

    private EnvironmentRequirementStack(
            Kind kind,
            int begin,
            int end,
            int[] intValues,
            List<String> biomes,
            @Nullable String biomeType,
            @Nullable Weather weather) {
        this.kind = Objects.requireNonNull(kind);
        this.begin = begin;
        this.end = end;
        this.intValues = intValues == null ? new int[0] : intValues.clone();
        this.biomes = biomes == null ? Collections.emptyList() : Collections.unmodifiableList(biomes);
        this.biomeType = biomeType;
        this.weather = weather;
    }

    public static EnvironmentRequirementStack altitude(int begin, int end) {
        return new EnvironmentRequirementStack(Kind.ALTITUDE, begin, end, null, null, null, null);
    }

    public static EnvironmentRequirementStack time(int begin, int end) {
        return new EnvironmentRequirementStack(Kind.TIME, begin, end, null, null, null, null);
    }

    public static EnvironmentRequirementStack dimensions(int... dims) {
        return new EnvironmentRequirementStack(Kind.DIMENSION, 0, 0, dims, null, null, null);
    }

    public static EnvironmentRequirementStack moonPhases(int... phases) {
        return new EnvironmentRequirementStack(Kind.MOON_PHASE, 0, 0, phases, null, null, null);
    }

    public static EnvironmentRequirementStack biomes(List<String> registryNames, @Nullable String biomeType) {
        List<String> normalized = new java.util.ArrayList<>(registryNames.size());
        for (String name : registryNames) {
            if (name != null && !name.trim().isEmpty()) {
                normalized.add(BiomeResourceType.normalize(name));
            }
        }
        return new EnvironmentRequirementStack(Kind.BIOME, 0, 0, null, normalized, biomeType, null);
    }

    public static EnvironmentRequirementStack weather(Weather weather) {
        return new EnvironmentRequirementStack(Kind.WEATHER, 0, 0, null, null, null, Objects.requireNonNull(weather));
    }

    public boolean matches(Sensor sensor) {
        if (sensor == null) {
            return false;
        }
        return switch (kind) {
            case ALTITUDE -> {
                int y = sensor.altitude();
                yield y >= begin && y <= end;
            }
            case BIOME -> {
                String current = sensor.biomeRegistryName();
                if (current == null || current.isEmpty()) {
                    yield false;
                }
                String normalized = BiomeResourceType.normalize(current);
                for (String candidate : biomes) {
                    if (candidate.equals(normalized)) {
                        yield true;
                    }
                }
                yield false;
            }
            case DIMENSION -> {
                int dim = sensor.dimension();
                for (int d : intValues) {
                    if (d == dim) {
                        yield true;
                    }
                }
                yield false;
            }
            case MOON_PHASE -> {
                if (sensor.isDaytime()) {
                    yield false;
                }
                int phase = sensor.moonPhase();
                for (int p : intValues) {
                    if (p == phase) {
                        yield true;
                    }
                }
                yield false;
            }
            case TIME -> {
                int t = Math.floorMod((int) (sensor.worldTime() % 24000L), 24000);
                yield begin <= end ? (t >= begin && t <= end) : (t >= begin || t <= end);
            }
            case WEATHER ->
                switch (weather) {
                    case SUNNY -> !sensor.isRaining() && !sensor.isThundering();
                    case RAINING -> sensor.isRaining();
                    case SNOWING -> (sensor.isRaining() || sensor.isThundering()) && sensor.canSnowAt();
                    case THUNDERING -> sensor.isThundering();
                };
        };
    }

    @Override
    public String diagnosticName() {
        return "craftcheck.failure.mmceu.environment." + kind.failureSuffix;
    }

    @Override
    public String displayKey() {
        return switch (kind) {
            case ALTITUDE -> "altitude:" + begin + ".." + end;
            case TIME -> "time:" + begin + ".." + end;
            case DIMENSION -> "dimension:" + Arrays.toString(intValues);
            case MOON_PHASE -> "moonphase:" + Arrays.toString(intValues);
            case BIOME -> "biome:" + biomes;
            case WEATHER -> "weather:" + weather.name().toLowerCase(Locale.ROOT);
        };
    }

    @Override
    public long amount() {
        return 1L;
    }

    @Override
    public EnvironmentRequirementStack withAmount(long amount) {
        return this;
    }

    @Override
    public boolean sameKey(EnvironmentRequirementStack other) {
        return kind == other.kind
                && begin == other.begin
                && end == other.end
                && Arrays.equals(intValues, other.intValues)
                && biomes.equals(other.biomes)
                && Objects.equals(biomeType, other.biomeType)
                && weather == other.weather;
    }
}
