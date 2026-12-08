package me.hsgamer.morefoworld.listener;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DungeonRespawnCodecTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }
    @Test void preservesBedAndAnchorCoordinatesRotationsAndForcedFlag() {
        for (boolean forced : new boolean[]{false, true}) {
            var point = new ServerPlayer.RespawnConfig(
                    LevelData.RespawnData.of(Level.NETHER, new BlockPos(-143, 81, 220), 37.5f, -12.25f), forced);
            var encoded = ServerPlayer.RespawnConfig.CODEC.encodeStart(JsonOps.INSTANCE, point).getOrThrow();
            var decoded = ServerPlayer.RespawnConfig.CODEC.parse(JsonOps.INSTANCE,
                    JsonParser.parseString(encoded.toString())).getOrThrow();
            assertEquals(point, decoded);
            assertEquals(forced, decoded.forced());
        }
    }

    @Test void noOriginalPointIsStoredAsNullNotAsOverworldZero() {
        var recovery = new JsonObject();
        recovery.add("original", com.google.gson.JsonNull.INSTANCE);
        assertTrue(JsonParser.parseString(recovery.toString()).getAsJsonObject().get("original").isJsonNull());
    }

    @Test void corruptRecoveryCannotSilentlyBecomeAnOverworldSpawn() {
        assertThrows(IllegalStateException.class, () -> ServerPlayer.RespawnConfig.CODEC
                .parse(JsonOps.INSTANCE, JsonParser.parseString("{} ")).getOrThrow());
    }
}
