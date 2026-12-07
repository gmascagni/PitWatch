package com.pitwatch.app.data

import kotlin.math.roundToInt

data class CookPreset(
    val id: String,
    val name: String,
    val shortName: String,
    val category: String,
    val defaultWeightLbs: Float,
    val minWeightLbs: Float,
    val maxWeightLbs: Float,
    val minutesPerLb: Int,
    val baseOverheadMinutes: Int,
    val pitTempF: Int,
    val pitLowAlarmF: Int,
    val pitHighAlarmF: Int,
    val pullTempF: Int,
    val keepWarmF: Int,
    val restMinutes: Int,
    val woodPairings: List<String>,
    val wrapAdvice: String,
    val fuelSetup: String,
    val recommendRampMode: Boolean
) {
    fun estimatedCookMinutes(weightLbs: Float): Int =
        (weightLbs * minutesPerLb).roundToInt() + baseOverheadMinutes

    fun formatEstimatedDuration(weightLbs: Float): String {
        val total = estimatedCookMinutes(weightLbs)
        val hours = total / 60
        val mins = total % 60
        return when {
            hours > 0 && mins == 0 -> "~$hours hr${if (hours == 1) "" else "s"}"
            hours > 0 -> "~${hours}h ${mins}m"
            else -> "${mins}m"
        }
    }

    fun formatRestDuration(): String {
        val hours = restMinutes / 60
        val mins = restMinutes % 60
        return when {
            hours > 0 && mins == 0 -> "$hours hr${if (hours == 1) "" else "s"}"
            hours > 0 -> "${hours}h ${mins}m"
            else -> "$mins min"
        }
    }
}

object CookPresetsCatalog {
    val all: List<CookPreset> = listOf(
        CookPreset(
            id = "brisket",
            name = "Whole Packer Brisket",
            shortName = "Brisket",
            category = "Beef",
            defaultWeightLbs = 12.0f,
            minWeightLbs = 6.0f,
            maxWeightLbs = 20.0f,
            minutesPerLb = 65,
            baseOverheadMinutes = 60,
            pitTempF = 225,
            pitLowAlarmF = 205,
            pitHighAlarmF = 250,
            pullTempF = 203,
            keepWarmF = 155,
            restMinutes = 120,
            woodPairings = listOf("Post Oak", "Hickory", "Cherry"),
            wrapAdvice = "Expect stall around 160–170°F. Wrap tightly in pink butcher paper once bark sets (~168°F); pull by probe tenderness around 201–205°F.",
            fuelSetup = "Full basket lump charcoal + 4 chunks seasoned wood buried in layers",
            recommendRampMode = true
        ),
        CookPreset(
            id = "pork_butt",
            name = "Pork Butt (Pulled Pork)",
            shortName = "Pork Butt",
            category = "Pork",
            defaultWeightLbs = 8.5f,
            minWeightLbs = 4.0f,
            maxWeightLbs = 12.0f,
            minutesPerLb = 75,
            baseOverheadMinutes = 45,
            pitTempF = 235,
            pitLowAlarmF = 215,
            pitHighAlarmF = 265,
            pullTempF = 204,
            keepWarmF = 165,
            restMinutes = 60,
            woodPairings = listOf("Apple", "Hickory", "Pecan"),
            wrapAdvice = "Optional foil boat or peach paper wrap at 165°F. Bone slips clean out around 203–205°F.",
            fuelSetup = "Full firebox lump charcoal + 3–4 apple/hickory chunks",
            recommendRampMode = true
        ),
        CookPreset(
            id = "st_louis_ribs",
            name = "St. Louis Spare Ribs",
            shortName = "St. Louis",
            category = "Pork",
            defaultWeightLbs = 3.5f,
            minWeightLbs = 2.0f,
            maxWeightLbs = 5.5f,
            minutesPerLb = 40,
            baseOverheadMinutes = 160,
            pitTempF = 250,
            pitLowAlarmF = 230,
            pitHighAlarmF = 275,
            pullTempF = 198,
            keepWarmF = 155,
            restMinutes = 20,
            woodPairings = listOf("Cherry", "Apple", "Pecan"),
            wrapAdvice = "No-wrap 4–5 hrs at 250°F or 3-1.5-0.5 method. Bend test passes when meat cracks cleanly and hits ~196–200°F between bones.",
            fuelSetup = "Medium lump load + 2–3 fruitwood chunks + drip pan",
            recommendRampMode = false
        ),
        CookPreset(
            id = "baby_back_ribs",
            name = "Baby Back Ribs",
            shortName = "Baby Backs",
            category = "Pork",
            defaultWeightLbs = 2.5f,
            minWeightLbs = 1.5f,
            maxWeightLbs = 4.0f,
            minutesPerLb = 35,
            baseOverheadMinutes = 145,
            pitTempF = 250,
            pitLowAlarmF = 230,
            pitHighAlarmF = 275,
            pullTempF = 196,
            keepWarmF = 150,
            restMinutes = 15,
            woodPairings = listOf("Apple", "Cherry", "Maple"),
            wrapAdvice = "Loin back dries faster than spares — spritz hourly after hour 2 and pull right when bones wiggle freely.",
            fuelSetup = "Medium lump load + 2 cherry chunks",
            recommendRampMode = false
        ),
        CookPreset(
            id = "spatchcock_chicken",
            name = "Spatchcock Whole Chicken",
            shortName = "Chicken",
            category = "Poultry",
            defaultWeightLbs = 4.5f,
            minWeightLbs = 3.0f,
            maxWeightLbs = 7.0f,
            minutesPerLb = 15,
            baseOverheadMinutes = 15,
            pitTempF = 350,
            pitLowAlarmF = 325,
            pitHighAlarmF = 385,
            pullTempF = 162,
            keepWarmF = 145,
            restMinutes = 15,
            woodPairings = listOf("Apple", "Cherry", "Alder"),
            wrapAdvice = "Cook hot for crisp skin. Probe deepest breast center; pull at 162°F (carries over to 165°F) while thighs reach 175–180°F.",
            fuelSetup = "Clean burning lump bed at 350°F + 1 small fruitwood chunk",
            recommendRampMode = false
        ),
        CookPreset(
            id = "prime_rib",
            name = "Bone-In Prime Rib Roast",
            shortName = "Prime Rib",
            category = "Beef",
            defaultWeightLbs = 7.0f,
            minWeightLbs = 4.0f,
            maxWeightLbs = 14.0f,
            minutesPerLb = 26,
            baseOverheadMinutes = 25,
            pitTempF = 235,
            pitLowAlarmF = 215,
            pitHighAlarmF = 255,
            pullTempF = 128,
            keepWarmF = 135,
            restMinutes = 30,
            woodPairings = listOf("Oak", "Pecan", "Cherry"),
            wrapAdvice = "Pull at 125–128°F for edge-to-edge medium rare; rest loosely tented 25–30 min, then optional 500°F crust sear.",
            fuelSetup = "Clean lump + 2 mild oak/pecan chunks, convEGGtor (indirect)",
            recommendRampMode = true
        ),
        CookPreset(
            id = "tri_tip",
            name = "Tri-Tip (Reverse Sear)",
            shortName = "Tri-Tip",
            category = "Beef",
            defaultWeightLbs = 2.5f,
            minWeightLbs = 1.5f,
            maxWeightLbs = 4.5f,
            minutesPerLb = 24,
            baseOverheadMinutes = 15,
            pitTempF = 225,
            pitLowAlarmF = 205,
            pitHighAlarmF = 245,
            pullTempF = 122,
            keepWarmF = 130,
            restMinutes = 12,
            woodPairings = listOf("Red Oak", "Mesquite", "Hickory"),
            wrapAdvice = "Smoke slowly to 118–122°F, pull & open vents for direct cast-iron sear 90 sec/side to 132°F final.",
            fuelSetup = "Direct/indirect split zone with red oak chunk",
            recommendRampMode = false
        ),
        CookPreset(
            id = "turkey_breast",
            name = "Texas-Style Turkey Breast",
            shortName = "Turkey Breast",
            category = "Poultry",
            defaultWeightLbs = 5.0f,
            minWeightLbs = 2.5f,
            maxWeightLbs = 8.0f,
            minutesPerLb = 28,
            baseOverheadMinutes = 25,
            pitTempF = 265,
            pitLowAlarmF = 245,
            pitHighAlarmF = 290,
            pullTempF = 160,
            keepWarmF = 145,
            restMinutes = 20,
            woodPairings = listOf("Cherry", "Apple", "Post Oak"),
            wrapAdvice = "Wrap in foil with unsalted butter at 140°F; pull at 158–160°F so carry-over keeps breast ultra juicy.",
            fuelSetup = "Medium lump load + convEGGtor indirect + 2 cherry chunks",
            recommendRampMode = false
        ),
        CookPreset(
            id = "pork_belly",
            name = "Smoked Pork Belly Burnt Ends",
            shortName = "Pork Belly",
            category = "Pork",
            defaultWeightLbs = 5.0f,
            minWeightLbs = 2.5f,
            maxWeightLbs = 10.0f,
            minutesPerLb = 35,
            baseOverheadMinutes = 120,
            pitTempF = 250,
            pitLowAlarmF = 230,
            pitHighAlarmF = 275,
            pullTempF = 202,
            keepWarmF = 155,
            restMinutes = 20,
            woodPairings = listOf("Apple", "Cherry", "Hickory"),
            wrapAdvice = "Smoke whole slab or 1.5-inch cubes until deep mahogany (~165°F), then transfer to a foil pan with butter, brown sugar & BBQ glaze until probe-tender at 200–203°F.",
            fuelSetup = "Medium lump load + convEGGtor indirect + 2–3 apple or cherry chunks",
            recommendRampMode = false
        ),
        CookPreset(
            id = "spatchcock_turkey",
            name = "Spatchcock Whole Turkey",
            shortName = "Turkey",
            category = "Poultry",
            defaultWeightLbs = 13.0f,
            minWeightLbs = 8.0f,
            maxWeightLbs = 20.0f,
            minutesPerLb = 13,
            baseOverheadMinutes = 20,
            pitTempF = 325,
            pitLowAlarmF = 300,
            pitHighAlarmF = 355,
            pullTempF = 161,
            keepWarmF = 145,
            restMinutes = 30,
            woodPairings = listOf("Apple", "Cherry", "Pecan"),
            wrapAdvice = "Remove backbone and press flat for even heat. Probe deepest breast center; pull at 161°F (carries over to 165°F) while legs finish ~175°F with crisp golden skin.",
            fuelSetup = "Full clean lump load at 325°F + convEGGtor indirect + 1–2 mild fruitwood chunks",
            recommendRampMode = false
        ),
        CookPreset(
            id = "chuck_roast",
            name = "Smoked Chuck Roast (Pulled Beef)",
            shortName = "Chuck Roast",
            category = "Beef",
            defaultWeightLbs = 3.5f,
            minWeightLbs = 2.0f,
            maxWeightLbs = 6.0f,
            minutesPerLb = 90,
            baseOverheadMinutes = 60,
            pitTempF = 240,
            pitLowAlarmF = 220,
            pitHighAlarmF = 265,
            pullTempF = 205,
            keepWarmF = 155,
            restMinutes = 45,
            woodPairings = listOf("Post Oak", "Hickory", "Cherry"),
            wrapAdvice = "Smoke unwrapped until dark bark sets around 165°F, then braise covered in foil with beef broth until fork-tender for pulling at 204–206°F (or slice at 195°F).",
            fuelSetup = "Medium-full lump load + convEGGtor with drip pan + 2–3 oak or hickory chunks",
            recommendRampMode = true
        ),
        CookPreset(
            id = "reverse_sear_ribeye",
            name = "Reverse-Sear Cowboy Ribeye",
            shortName = "Ribeye",
            category = "Beef",
            defaultWeightLbs = 2.2f,
            minWeightLbs = 1.0f,
            maxWeightLbs = 4.5f,
            minutesPerLb = 18,
            baseOverheadMinutes = 20,
            pitTempF = 225,
            pitLowAlarmF = 205,
            pitHighAlarmF = 245,
            pullTempF = 115,
            keepWarmF = 125,
            restMinutes = 10,
            woodPairings = listOf("Oak", "Hickory", "Cherry"),
            wrapAdvice = "Smoke gently over indirect heat until internal center hits 112–115°F for medium-rare. Lift convEGGtor out, open vents for a 550°F direct sear 60–90 sec/side to 130°F.",
            fuelSetup = "Lump charcoal with convEGGtor for indirect smoke, then direct cast-iron sear",
            recommendRampMode = false
        )
    )
}
