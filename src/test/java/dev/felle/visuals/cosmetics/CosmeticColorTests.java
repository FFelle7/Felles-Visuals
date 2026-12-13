package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkySettings;
import java.nio.file.Files;
import java.nio.file.Path;
import static dev.felle.visuals.cosmetics.CosmeticCategory.*;

/** Independent tile colours, signature defaults, set colours, worn colours, legacy migration and restart persistence. */
public final class CosmeticColorTests {
    public static void main(String[] args) throws Exception {
        int fire = CosmeticStyle.FIRE.signatureColor(), galaxy = CosmeticStyle.GALAXY.signatureColor();
        int storm = CosmeticStyle.STORM.signatureColor(), neon = CosmeticStyle.NEON.signatureColor();
        assert fire >= 0 && galaxy >= 0 && storm >= 0 && neon >= 0 : "Fire, Galaxy, Storm and Neon have a colour of their own";
        assert fire != galaxy && galaxy != storm && storm != neon && fire != storm : "Signature colours differ";
        assert CosmeticStyle.SOLID.signatureColor() < 0 && CosmeticStyle.THORNROSE.signatureColor() < 0 : "Other styles have none";

        SkySettings s = new SkySettings();
        assert s.cosmeticColor(WINGS, "FIRE") == fire && s.cosmeticColor(HEADBAND, "GALAXY") == galaxy && s.cosmeticColor(CAPE, "STORM") == storm
            : "Recolourable styles start in their signature colour in every slot";
        assert s.cosmeticColor(CAPE, "FIRE") == fire : "The cape remembered by default starts in fire's colour";
        assert s.cosmeticColor(WINGS, "THORNROSE") == 0x222222 && s.cosmeticColor(HEADBAND, "SOLID") == 0xFFFFFF : "Other styles keep the slot defaults";

        s.selectCosmeticStyle(WINGS, "FIRE");
        assert s.wingsColor == fire : "Wearing an uncoloured style wears its signature colour";
        s.setCosmeticColor(WINGS, "FIRE", 0x112233);
        s.setCosmeticColor(WINGS, "STORM", 0x445566);
        assert s.wingsPattern.equals("FIRE") && s.wingsColor == 0x112233 : "Editing another tile must not recolour the worn wings";
        assert s.cosmeticColor(WINGS, "GALAXY") == galaxy : "Untouched wings keep their own default";
        assert s.cosmeticColor(HEADBAND, "FIRE") == fire : "Matching styles in other slots stay independent";
        s.selectCosmeticStyle(WINGS, "STORM");
        assert s.wingsColor == 0x445566 : "Wearing a tile uses its saved colour";
        s.selectCosmeticStyle(WINGS, "FIRE");
        assert s.wingsColor == 0x112233 : "Switching back restores the first tile";

        s.setSetColor("GALAXY", 0x00FF88);
        assert s.cosmeticColor(WINGS, "GALAXY") == 0x00FF88 && s.cosmeticColor(HEADBAND, "GALAXY") == 0x00FF88 && s.cosmeticColor(CAPE, "GALAXY") == 0x00FF88
            : "A set colour reaches the wings, headband and cape";
        assert s.wingsColor == 0x112233 : "Colouring another set leaves the worn wings alone";
        s.setSetColor("FIRE", 0x334455);
        assert s.wingsColor == 0x334455 : "Colouring the worn set recolours what is worn";
        s.setCosmeticColor(WINGS, "FIRE", 0x112233);

        s.selectCosmeticStyle(HEADBAND, "FIRE");
        s.setCosmeticColor(HEADBAND, "FIRE", 0x778899);
        s.selectCosmeticStyle(CAPE, "FIRE");
        s.setCosmeticColor(CAPE, "FIRE", 0xAABBCC);
        s.setCosmeticColor(CAPE, "ECLIPSE", 0xFEDCBA);
        assert s.capeColor == 0xAABBCC && s.bandanaColor == 0x778899 && s.wingsColor == 0x112233;
        s.selectCosmeticStyle(CAPE, "ECLIPSE");
        assert s.capeColor == 0xFEDCBA;

        Path file = Files.createTempFile(Path.of("build"), "cosmetic-colours-", ".json");
        try {
            s.save(file);
            SkySettings copy = SkySettings.load(file);
            assert copy.cosmeticColor(WINGS, "FIRE") == 0x112233 && copy.cosmeticColor(WINGS, "STORM") == 0x445566 : "Saved picks survive a restart";
            assert copy.cosmeticColor(HEADBAND, "FIRE") == 0x778899 && copy.cosmeticColor(CAPE, "FIRE") == 0xAABBCC;
            assert copy.cosmeticColor(CAPE, "ECLIPSE") == 0xFEDCBA;

            // A settings file from before the per-style colour map: the scalar colours belong to what was worn.
            Files.writeString(file, "{\"wingsPattern\":\"SOLID\",\"wingsColor\":1193046,\"bandanaPattern\":\"SOLID\",\"bandanaColor\":6636321,\"capeTheme\":\"ECLIPSE\",\"capeColor\":11259375}");
            copy = SkySettings.load(file);
            assert copy.cosmeticColor(WINGS, "SOLID") == 0x123456 && copy.cosmeticColor(WINGS, "STORM") == storm : "Legacy colours belong only to the selected cosmetic";
            assert copy.cosmeticColor(HEADBAND, "SOLID") == 0x654321 && copy.cosmeticColor(CAPE, "ECLIPSE") == 0xABCDEF;
            copy.selectCosmeticStyle(WINGS, "GALAXY");
            copy.selectCosmeticStyle(WINGS, "SOLID");
            assert copy.wingsColor == 0x123456 : "Legacy choice survives switching styles";
            copy.save(file);
            assert SkySettings.load(file).cosmeticColor(WINGS, "SOLID") == 0x123456;

            // Before signature colours existed, switching styles saved the old white fallbacks; they must not hide the new defaults.
            Files.writeString(file, "{\"wingsPattern\":\"FIRE\",\"wingsColor\":2236962,\"bandanaPattern\":\"STORM\",\"bandanaColor\":16777215,\"capeTheme\":\"GALAXY\",\"capeColor\":0,"
                + "\"cosmeticColors\":{\"WINGS:GALAXY\":2236962,\"WINGS:THORNROSE\":1193046,\"HEADBAND:NEON\":255}}");
            copy = SkySettings.load(file);
            assert copy.wingsColor == fire && copy.bandanaColor == storm && copy.capeColor == galaxy : "Worn recolourable styles move to their signature colour once";
            assert copy.cosmeticColor(WINGS, "GALAXY") == galaxy && copy.cosmeticColor(HEADBAND, "NEON") == neon : "Saved colours of those styles are reset once";
            assert copy.cosmeticColor(WINGS, "THORNROSE") == 0x123456 : "Other styles' colours are left alone";
            copy.setCosmeticColor(WINGS, "FIRE", 0);
            copy.save(file);
            assert SkySettings.load(file).wingsColor == 0 : "A colour picked after the reset stays, black included";

            Files.writeString(file, "{\"cosmeticDefaultsVersion\":1,\"cosmeticColors\":{\"WINGS:FIRE\":null,\"WINGS:STORM\":\"bad\",\"CAPE:FIRE\":16711935},\"brightness\":1.3}");
            copy = SkySettings.load(file);
            assert copy.brightness == 1.3f && copy.cosmeticColor(CAPE, "FIRE") == 0xFF00FF : "Bad entries recover without discarding valid settings";
            assert copy.cosmeticColor(WINGS, "FIRE") == fire;
            copy.setCosmeticColor(WINGS, "FIRE", 0xFF123456);
            assert copy.cosmeticColor(WINGS, "FIRE") == 0x123456 : "Colours are bounded RGB";
            copy.cosmeticColors = null;
            copy.normalize();
            assert copy.cosmeticColors != null;
            System.out.println("Independent cosmetic colours, signature defaults, set colours, migration and persistence passed");
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
