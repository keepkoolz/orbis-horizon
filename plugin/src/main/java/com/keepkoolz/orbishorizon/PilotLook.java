package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.protocol.PlayerSkin;

import java.util.List;

/** Gender, first name and gendered look of an airship pilot, all drawn deterministically from the crew seed. Pure. */
final class PilotLook {
    enum Gender { FEMALE, MALE }

    static final List<String> FEMALE_NAMES = List.of("Amélie", "Margot", "Rose", "Ada", "Louise", "Hélène", "Clara", "Iris", "Jeanne", "Ottilie",
            "Mathilde", "Eugénie", "Adèle", "Léonie", "Odette", "Philippine", "Joséphine", "Colette", "Berthe", "Cécile",
            "Agathe", "Blanche", "Camille", "Daphné", "Esmé", "Fanny", "Gisèle", "Honorine", "Isaure", "Maëlle",
            "Adélaïde", "Albertine", "Alix", "Alice", "Anaïs", "Angèle", "Annette", "Antoinette", "Apolline", "Augustine",
            "Aurore", "Bérénice", "Bernadette", "Capucine", "Céleste", "Charlotte", "Clémence", "Clotilde", "Constance", "Coralie",
            "Delphine", "Denise", "Diane", "Edmée", "Éléonore", "Élise", "Elsa", "Émeline", "Emma", "Ernestine",
            "Estelle", "Eulalie", "Éva", "Félicie", "Flavie", "Florence", "Gabrielle", "Geneviève", "Georgette", "Germaine",
            "Hermine", "Hortense", "Ida", "Inès", "Irène", "Jacqueline", "Juliette", "Justine", "Laure", "Léa",
            "Lise", "Lucie", "Lucienne", "Madeleine", "Marcelle", "Marguerite", "Marianne", "Marthe", "Maud", "Mélanie",
            "Mireille", "Nina", "Noémie", "Octavie", "Olympe", "Pauline", "Pénélope", "Perrine", "Rosalie", "Sabine",
            "Salomé", "Sidonie", "Simone", "Solange", "Suzanne", "Sylvie", "Thérèse", "Valentine", "Victoire", "Violette",
            "Virginie", "Yvonne", "Zélie", "Zoé", "Ninon", "Lison", "Faustine", "Armance", "Ondine", "Aglaé");
    static final List<String> MALE_NAMES = List.of("Gaspard", "Jules", "Émile", "Victor", "Théodore", "Auguste", "Léon", "Armand", "Félix", "Hector",
            "Ambroise", "Barnabé", "Casimir", "Désiré", "Eugène", "Fulbert", "Gustave", "Horace", "Ignace", "Jérôme",
            "Lucien", "Maurice", "Octave", "Prosper", "Quentin", "Raoul", "Séraphin", "Tancrède", "Ulysse", "Wilfrid",
            "Achille", "Adrien", "Aimé", "Alban", "Albert", "Alcide", "Alexandre", "Alphonse", "Anatole", "André",
            "Anselme", "Antoine", "Aristide", "Arsène", "Arthur", "Aubin", "Augustin", "Basile", "Baptiste", "Benoît",
            "Bertrand", "Blaise", "Célestin", "Charles", "Clément", "Constant", "Corentin", "Cyprien", "Damien", "Denis",
            "Edgar", "Edmond", "Édouard", "Élie", "Éloi", "Émilien", "Ernest", "Étienne", "Évariste", "Fernand",
            "Firmin", "Florent", "Frédéric", "Gabin", "Gaston", "Georges", "Germain", "Gilbert", "Gilles", "Grégoire",
            "Guillaume", "Henri", "Honoré", "Hubert", "Isidore", "Jacques", "Joachim", "Joseph", "Josselin", "Julien",
            "Justin", "Lazare", "Léandre", "Léopold", "Louis", "Marcel", "Marius", "Martin", "Mathurin", "Maxime",
            "Michel", "Narcisse", "Nestor", "Noël", "Norbert", "Olivier", "Paul", "Philémon", "Pierre", "Rémi",
            "René", "Roland", "Romain", "Siméon", "Simon", "Sylvain", "Thibault", "Timothée", "Urbain", "Valentin");
    /** Hair colours a resident may have (ids of the game's Hair gradient set): natural tints only. */
    static final List<String> NATURAL_HAIR_COLOURS = List.of("PitchBlack", "Black", "BrownDarker", "BrownDark", "BrownSemiDark", "Brown",
            "BrownSemiLight", "BrownLight", "Blond", "BlondPlatinum", "BlondSand", "BlondStrawberry", "BlondCaramel", "Copper", "Red",
            "RedDark", "White", "GreyAsh", "Grey");
    static final List<String> FEMALE_FACES = List.of("Face_Eyelashes", "Face_Eyelashes_Top", "Face_MakeUp", "Face_MakeUp_Freckles",
            "Face_Makeup_Blush", "Face_Almond_Eyes");
    static final List<String> MALE_FACES = List.of("Face_Neutral", "Face_Stubble", "Face_Scar", "Face_Aged", "Face_Tired_Eyes", "Face_Sunken");
    static final List<String> FEMALE_HAIR = List.of("BobCut", "PonyTail", "Bun", "Braid", "BraidDouble", "SideBuns", "WavyPonytail", "Curly",
            "Simple", "WidePonytail", "BraidedPonytail", "ThickBraid", "WavyLong", "MessyBobcut", "RoseBun");
    static final List<String> MALE_HAIR = List.of("Morning", "ShortQuiff", "Quiff", "Lazy", "Messy", "Undercut", "Sideslick",
            "MidSinglePart", "Windswept", "Stormy", "VikinManBun");

    private PilotLook() {
    }

    /** SplitMix64 finaliser: spreads the bits of a small seed. */
    private static long mix(long z) {
        z = (z + 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    static Gender gender(long seed) {
        return (mix(seed) & 1L) == 0 ? Gender.FEMALE : Gender.MALE;
    }

    private static int pick(long seed, int salt, int size) {
        return (int) Long.remainderUnsigned(mix(seed ^ (0x1234567L * salt)) >>> 8, size);
    }

    /** First name of a crew member for chat lines, or a neutral fallback when the record is gone. */
    static String nameOf(CrewRecord crew) {
        return crew != null ? firstName(crew.seed()) : "Le pilote";
    }

    static String firstName(long seed) {
        return firstName(seed, gender(seed));
    }

    /** First name drawn from the list of a given gender, which need not be the one the seed gives. */
    static String firstName(long seed, Gender gender) {
        List<String> l = names(gender);
        return l.get(nameIndex(seed, l.size()));
    }

    /** The first names of a gender. */
    static List<String> names(Gender gender) {
        return gender == Gender.FEMALE ? FEMALE_NAMES : MALE_NAMES;
    }

    /** Index of the first name a seed draws in a list of that size. */
    static int nameIndex(long seed, int size) {
        return pick(seed, 1, size);
    }

    /** True when the face of a skin is one of the faces of a gender (the id before its colour). Pure. */
    static boolean looksLike(PlayerSkin skin, Gender gender) {
        if (skin == null || skin.face == null) {
            return false;
        }
        int dot = skin.face.indexOf('.');
        String id = dot < 0 ? skin.face : skin.face.substring(0, dot);
        return (gender == Gender.FEMALE ? FEMALE_FACES : MALE_FACES).contains(id);
    }

    /** Replaces the id of a drawn value, keeping only its colour (second segment): a variant belongs to the old part. */
    static String replaceId(String drawn, String id) {
        if (drawn == null) {
            return id;
        }
        int dot = drawn.indexOf('.');
        if (dot < 0) {
            return id;
        }
        int next = drawn.indexOf('.', dot + 1);
        return id + (next < 0 ? drawn.substring(dot) : drawn.substring(dot, next));
    }

    /** Colour of a drawn value "Id.Colour[.Variant]" (its second segment), or null when it has none. */
    static String colourOf(String drawn) {
        if (drawn == null) {
            return null;
        }
        int dot = drawn.indexOf('.');
        if (dot < 0) {
            return null;
        }
        int next = drawn.indexOf('.', dot + 1);
        String colour = next < 0 ? drawn.substring(dot + 1) : drawn.substring(dot + 1, next);
        return colour.isEmpty() ? null : colour;
    }

    /** The drawn value with another colour, its id and variant kept. A value without colour is returned as it is. */
    static String withColour(String drawn, String colour) {
        if (drawn == null || colourOf(drawn) == null) {
            return drawn;
        }
        int dot = drawn.indexOf('.');
        int next = drawn.indexOf('.', dot + 1);
        return drawn.substring(0, dot + 1) + colour + (next < 0 ? "" : drawn.substring(next));
    }

    /**
     * Brings the haircut to a natural colour (drawn from the seed when it is not one) and gives the facial hair and the eyebrows the
     * colour of the haircut. A haircut without colour leaves the skin as it is.
     */
    static void matchHairColours(PlayerSkin skin, long seed) {
        String colour = colourOf(skin.haircut);
        if (colour == null) {
            return;
        }
        if (!NATURAL_HAIR_COLOURS.contains(colour)) {
            colour = NATURAL_HAIR_COLOURS.get(pick(seed, 4, NATURAL_HAIR_COLOURS.size()));
            skin.haircut = withColour(skin.haircut, colour);
        }
        skin.facialHair = withColour(skin.facialHair, colour);
        skin.eyebrows = withColour(skin.eyebrows, colour);
    }

    /** Gives the skin the face, haircut and facial hair of the pilot's gender, and the hair one natural colour. */
    static void applyGender(PlayerSkin skin, long seed) {
        applyGender(skin, seed, true);
    }

    /** As {@link #applyGender(PlayerSkin, long)}; without {@code colours} the hair colours the skin was drawn with are left alone. */
    static void applyGender(PlayerSkin skin, long seed, boolean colours) {
        applyGender(skin, seed, colours, gender(seed));
    }

    /** As {@link #applyGender(PlayerSkin, long, boolean)} with a given gender in place of the one the seed gives. */
    static void applyGender(PlayerSkin skin, long seed, boolean colours, Gender gender) {
        boolean female = gender == Gender.FEMALE;
        List<String> faces = female ? FEMALE_FACES : MALE_FACES;
        List<String> hair = female ? FEMALE_HAIR : MALE_HAIR;
        skin.face = replaceId(skin.face, faces.get(pick(seed, 2, faces.size())));
        skin.haircut = replaceId(skin.haircut, hair.get(pick(seed, 3, hair.size())));
        if (colourOf(skin.haircut) == null) {
            // a draw without a haircut colour leaves a haircut the game refuses (validateSkin reads the colour): give it a natural one
            skin.haircut += "." + NATURAL_HAIR_COLOURS.get(pick(seed, 4, NATURAL_HAIR_COLOURS.size()));
        }
        if (female) {
            skin.facialHair = null;
        }
        if (colours) {
            matchHairColours(skin, seed);
        }
    }
}
