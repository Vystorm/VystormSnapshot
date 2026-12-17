package at.esoren.vystormsnapshot.render;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which model and which textures a mob gets (1.26.0). Texture names are only names here; no Minecraft file is used. Any thread. */
class MobLookTest {
    private static MobLook.Look look(String type, MobLook.Traits traits, String... textures) {
        Set<String> names = Set.of(textures);
        return MobLook.resolve(type, traits, names::contains, MobModels.all().keySet()::contains);
    }

    private static MobLook.Traits plain() { return MobLook.Traits.of(null); }

    @Test void givenTheTextureNamesOfEachGameVersion_whenACowIsLookedUp_thenTheNewestNameThereIsTaken() {
        assertEquals(List.of("cow/cow_temperate"), look("cow", plain(), "cow/cow_temperate", "cow/cow").parts().get(0).textures(), "26.1 and newer");
        assertEquals(List.of("cow/temperate_cow"), look("cow", plain(), "cow/temperate_cow").parts().get(0).textures(), "1.21.5 to 1.21.11");
        assertEquals(List.of("cow/cow"), look("cow", plain(), "cow/cow").parts().get(0).textures(), "before 1.21.5");
        assertEquals("cow", look("cow", plain(), "cow/cow").parts().get(0).model());
    }

    @Test void givenACowVariant_whenLookedUp_thenItsOwnModelAndTextureAreUsed() {
        var cold = look("cow", MobLook.Traits.of("cold"), "cow/cow_cold", "cow/cow_temperate");
        assertEquals("cow_cold", cold.parts().get(0).model());
        assertEquals(List.of("cow/cow_cold"), cold.parts().get(0).textures());
        assertEquals("pig_cold", look("pig", MobLook.Traits.of("cold"), "pig/pig_cold").parts().get(0).model());
        assertEquals("chicken_cold", look("chicken", MobLook.Traits.of("cold"), "chicken/chicken_cold").parts().get(0).model());
        assertEquals(List.of("chicken"), look("chicken", plain(), "chicken").parts().get(0).textures(), "the old entity/chicken.png");
    }

    @Test void givenAMobWithoutModelOrWithoutTexture_whenLookedUp_thenThereIsNoLookAndItStaysAColouredBlock() {
        assertNull(look("guardian", plain(), "guardian"), "no model");
        assertNull(look("cow", plain()), "no texture in textures.zip");
        assertNull(look("cow", plain(), "pig/pig_temperate"), "only other mobs' textures");
        assertNull(MobLook.resolve("cow", plain(), name -> true, model -> false), "no model data");
    }

    @Test void givenABaby_whenItsTexturesExist_thenTheBabyModelIsUsedElseTheGrownModelAtHalfSize() {
        MobLook.Traits baby = plain().asBaby();
        var young = look("cow", baby, "cow/cow_temperate", "cow/cow_temperate_baby");
        assertEquals("cow_baby", young.parts().get(0).model());
        assertEquals(List.of("cow/cow_temperate_baby"), young.parts().get(0).textures());
        assertEquals(1, young.scale());
        var old = look("cow", baby, "cow/cow");
        assertEquals("cow", old.parts().get(0).model());
        assertEquals(0.5, old.scale(), "older versions have no baby textures");
        assertEquals("pig_baby", look("pig", MobLook.Traits.of("cold").asBaby(), "pig/pig_cold_baby").parts().get(0).model());
        assertEquals("horse_baby", look("skeleton_horse", baby, "horse/horse_skeleton_baby").parts().get(0).model());
    }

    @Test void givenASheep_whenLookedUp_thenTheWoolIsASecondPartInTheWoolColourAndASheepWithoutWoolHasNone() {
        var traits = new MobLook.Traits(null, null, null, null, null, false, false, false, false, 0xF9801D, 0, false);
        var sheep = look("sheep", traits, "sheep/sheep", "sheep/sheep_wool");
        assertEquals(2, sheep.parts().size());
        assertEquals("sheep_wool", sheep.parts().get(1).model());
        assertEquals(List.of(0xF9801D), sheep.parts().get(1).tints());
        assertEquals(List.of("sheep/sheep_fur"), look("sheep", traits, "sheep/sheep", "sheep/sheep_fur").parts().get(1).textures(), "name before 26.1");
        var sheared = new MobLook.Traits(null, null, null, null, null, false, true, false, false, 0xF9801D, 0, false);
        assertEquals(1, look("sheep", sheared, "sheep/sheep", "sheep/sheep_wool").parts().size());
        var lamb = look("sheep", traits.asBaby(), "sheep/sheep_baby", "sheep/sheep_wool_baby");
        assertEquals(List.of("sheep_baby", "sheep_baby_wool"), lamb.parts().stream().map(MobLook.Resolved::model).toList());
    }

    @Test void givenAVillager_whenLookedUp_thenBaseTypeAndProfessionAreLaidOverEachOther() {
        String[] textures = {"villager/villager", "villager/type/taiga", "villager/profession/farmer", "villager/villager_baby", "villager/baby/taiga"};
        var farmer = look("villager", new MobLook.Traits(null, null, null, "taiga", "farmer", false, false, false, false, 0xFFFFFF, 0, false), textures);
        assertEquals(List.of("villager/villager", "villager/type/taiga", "villager/profession/farmer"), farmer.parts().get(0).textures());
        var jobless = look("villager", new MobLook.Traits(null, null, null, "taiga", "none", false, false, false, false, 0xFFFFFF, 0, false), textures);
        assertEquals(List.of("villager/villager", "villager/type/taiga"), jobless.parts().get(0).textures());
        var child = look("villager", new MobLook.Traits(null, null, null, "taiga", "none", true, false, false, false, 0xFFFFFF, 0, false), textures);
        assertEquals("villager_baby", child.parts().get(0).model());
        assertEquals(List.of("villager/villager_baby", "villager/baby/taiga"), child.parts().get(0).textures());
        var missingType = look("villager", new MobLook.Traits(null, null, null, "unknown", "none", false, false, false, false, 0xFFFFFF, 0, false), textures);
        assertEquals(List.of("villager/villager"), missingType.parts().get(0).textures(), "a missing overlay is left out");
    }

    @Test void givenHorsesWolvesAndCats_whenLookedUp_thenTheirColourMarkingsAndMoodPickTheTexture() {
        var horse = look("horse", new MobLook.Traits(null, "dark_brown", "white_dots", null, null, false, false, false, false, 0xFFFFFF, 0, false),
                "horse/horse_darkbrown", "horse/horse_markings_whitedots");
        assertEquals(List.of("horse/horse_darkbrown", "horse/horse_markings_whitedots"), horse.parts().get(0).textures());
        var plainHorse = look("horse", new MobLook.Traits(null, "white", "none", null, null, false, false, false, false, 0xFFFFFF, 0, false), "horse/horse_white");
        assertEquals(List.of("horse/horse_white"), plainHorse.parts().get(0).textures());
        var tame = new MobLook.Traits("ashen", null, null, null, null, false, false, true, false, 0xFFFFFF, 0, false);
        assertEquals(List.of("wolf/wolf_ashen_tame"), look("wolf", tame, "wolf/wolf_ashen", "wolf/wolf_ashen_tame").parts().get(0).textures());
        assertEquals(List.of("wolf/wolf_ashen"), look("wolf", tame, "wolf/wolf_ashen").parts().get(0).textures());
        assertEquals(List.of("wolf/wolf"), look("wolf", MobLook.Traits.of("pale"), "wolf/wolf").parts().get(0).textures());
        assertEquals(List.of("cat/cat_all_black"), look("cat", MobLook.Traits.of("all_black"), "cat/cat_all_black").parts().get(0).textures());
        assertEquals(List.of("cat/all_black"), look("cat", MobLook.Traits.of("all_black"), "cat/all_black").parts().get(0).textures());
    }

    @Test void givenEveryTypeWithAModel_whenAllTexturesExist_thenEveryModelItNamesIsInTheModelFile() {
        Set<String> used = new HashSet<>();
        for (String type : MobLook.TYPES) for (String variant : new String[]{null, "cold", "warm", "brown"}) for (boolean baby : new boolean[]{false, true}) {
            var traits = new MobLook.Traits(variant, "chestnut", "white", "plains", "farmer", baby, false, false, false, 0xFFFFFF, 1, false);
            var look = MobLook.resolve(type, traits, name -> true, MobModels.all().keySet()::contains);
            assertNotNull(look, type);
            if (baby && look.scale() != 1) assertNull(MobModels.get(MobLook.babyModel(look.parts().get(0).model())), type + ": half size only without a baby model");
            for (var part : look.parts()) {
                assertNotNull(MobModels.get(part.model()), part.model());
                used.add(part.model());
            }
        }
        assertTrue(used.size() >= 100, "models in use: " + used.size());
    }

    @Test void givenEntityTexturePaths_whenChecked_thenOnlyPngsOfTheMobFoldersAreWanted() {
        assertTrue(MobLook.wantedEntityTexture("cow/cow_temperate.png"));
        assertTrue(MobLook.wantedEntityTexture("chicken.png"));
        assertTrue(MobLook.wantedEntityTexture("zombie_villager/profession/farmer.png"));
        assertFalse(MobLook.wantedEntityTexture("zombie_villager/profession_level/gold.png"));
        assertTrue(MobLook.wantedEntityTexture("enderman/enderman_eyes.png"));
        assertTrue(MobLook.wantedEntityTexture("witch.png"), "before the witch had its own folder");
        assertFalse(MobLook.wantedEntityTexture("guardian.png"), "no model: not read");
        assertFalse(MobLook.wantedEntityTexture("dragon/dragon.png"));
        assertFalse(MobLook.wantedEntityTexture("cow.png"));
        assertFalse(MobLook.wantedEntityTexture("cow/../../x.png"));
        assertFalse(MobLook.wantedEntityTexture("cow/cow.png.mcmeta"));
        assertFalse(MobLook.wantedEntityTexture(null));
    }

    /** Exercises colour behaviour. Any thread. */
    enum Colour { DARK_BROWN }

    @Test void givenGettersOfOtherServerVersions_whenRead_thenEnumsAndKeysGiveNamesAndMissingOnesGiveNull() {
        assertEquals("dark_brown", MobLook.name(Colour.DARK_BROWN));
        assertEquals("ashen", MobLook.name((org.bukkit.Keyed) () -> org.bukkit.NamespacedKey.minecraft("ashen")));
        assertNull(MobLook.name(null));
        Object holder = new Object() { public Colour getColor() { return Colour.DARK_BROWN; } };
        assertEquals("dark_brown", MobLook.key(holder, "getVariant", "getColor"), "the first getter that exists");
        assertNull(MobLook.key(holder, "getVariant"));
    }

    // ------------------------------------------------------------------ second round: more mobs

    @Test void givenAnEndermanOrAPhantom_whenLookedUp_thenTheirEyesAreASecondTextureOnTheSameFaces() {
        var enderman = look("enderman", plain(), "enderman/enderman", "enderman/enderman_eyes").parts();
        assertEquals(1, enderman.size());
        assertEquals("enderman", enderman.get(0).model());
        assertEquals(List.of("enderman/enderman", "enderman/enderman_eyes"), enderman.get(0).textures());
        assertEquals(List.of("enderman/enderman"), look("enderman", plain(), "enderman/enderman").parts().get(0).textures(), "eyes are optional");
        assertEquals(List.of("phantom", "phantom_eyes"), look("phantom", plain(), "phantom", "phantom_eyes").parts().get(0).textures(), "old loose names");
        assertNull(look("enderman", plain(), "enderman/enderman_eyes"), "no body texture: no model");
    }

    @Test void givenMobsThatComeInSizes_whenLookedUp_thenSlimesGrowWithTheirSizeAndPhantomsABit() {
        var slime = look("slime", plain().withSize(4), "slime/slime");
        assertEquals(List.of("slime", "slime_outer"), slime.parts().stream().map(MobLook.Resolved::model).toList(), "core, then the jelly");
        assertEquals(4, slime.scale(), 1e-9);
        assertEquals(1.3, look("phantom", plain().withSize(2), "phantom/phantom").scale(), 1e-9);
        assertEquals(1, look("magma_cube", plain().withSize(0), "slime/magmacube").scale(), 1e-9, "never smaller than size 1");
    }

    @Test void givenTheNamesOfOtherVersionsAndVariants_whenLookedUp_thenTheRightTextureIsFound() {
        assertEquals(List.of("witch"), look("witch", plain(), "witch").parts().get(0).textures(), "before the witch folder");
        assertEquals(List.of("rabbit/rabbit_white_splotched"), look("rabbit", MobLook.Traits.of("black_and_white"), "rabbit/rabbit_white_splotched").parts().get(0).textures());
        assertEquals(List.of("rabbit/caerbannog"), look("rabbit", MobLook.Traits.of("the_killer_bunny"), "rabbit/caerbannog").parts().get(0).textures());
        assertEquals(List.of("fox/fox_snow"), look("fox", MobLook.Traits.of("snow"), "fox/fox", "fox/fox_snow").parts().get(0).textures());
        assertEquals(List.of("bee/bee_angry_nectar"), look("bee", plain().angryWithNectar(true, true), "bee/bee", "bee/bee_angry_nectar").parts().get(0).textures());
        assertEquals(List.of("panda/panda_lazy"), look("panda", MobLook.Traits.of("lazy"), "panda/panda", "panda/panda_lazy").parts().get(0).textures());
        assertEquals(List.of("panda/panda"), look("panda", MobLook.Traits.of("normal"), "panda/panda").parts().get(0).textures());
        var llama = new MobLook.Traits(null, "gray", null, null, null, false, false, false, false, 0xFFFFFF, 0, false);
        assertEquals(List.of("llama/llama_gray"), look("trader_llama", llama, "llama/llama_gray").parts().get(0).textures());
        assertEquals("trader_llama", look("trader_llama", llama, "llama/llama_gray").parts().get(0).model());
        assertEquals("villager", look("wandering_trader", plain(), "wandering_trader/wandering_trader").parts().get(0).model());
    }

    @Test void givenBabiesOfTheSecondRound_whenLookedUp_thenTheirOddlyNamedTexturesAreFound() {
        var snifflet = look("sniffer", plain().asBaby(), "sniffer/sniffer", "sniffer/snifflet");
        assertEquals("sniffer_baby", snifflet.parts().get(0).model());
        assertEquals(List.of("sniffer/snifflet"), snifflet.parts().get(0).textures());
        var panda = look("panda", MobLook.Traits.of("aggressive").asBaby(), "panda/panda_aggressive", "panda/aggressive_panda_baby");
        assertEquals(List.of("panda/aggressive_panda_baby"), panda.parts().get(0).textures(), "baby pandas keep the old order of the name");
        var witch = look("witch", plain().asBaby(), "witch/witch");
        assertEquals(0.5, witch.scale(), 1e-9, "no baby model: the grown one at half size");
    }
}
