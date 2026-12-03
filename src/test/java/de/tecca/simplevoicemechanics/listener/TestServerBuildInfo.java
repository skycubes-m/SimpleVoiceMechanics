package de.tecca.simplevoicemechanics.listener;

import io.papermc.paper.ServerBuildInfo;
import net.kyori.adventure.key.Key;

import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;

/** Supplies the metadata required by Bukkit.setServer in the API-only listener fixture. */
public final class TestServerBuildInfo implements ServerBuildInfo {

    @Override
    public Key brandId() {
        return BRAND_PAPER_ID;
    }

    @Override
    public boolean isBrandCompatible(Key brandId) {
        return BRAND_PAPER_ID.equals(brandId);
    }

    @Override
    public String brandName() {
        return "Folia API test fixture";
    }

    @Override
    public String minecraftVersionId() {
        return "test";
    }

    @Override
    public String minecraftVersionName() {
        return "test";
    }

    @Override
    public OptionalInt buildNumber() {
        return OptionalInt.empty();
    }

    @Override
    public Instant buildTime() {
        return Instant.EPOCH;
    }

    @Override
    public Optional<String> gitBranch() {
        return Optional.empty();
    }

    @Override
    public Optional<String> gitCommit() {
        return Optional.empty();
    }

    @Override
    public String asString(StringRepresentation representation) {
        return brandName();
    }
}
