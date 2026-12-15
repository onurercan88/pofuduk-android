package com.pofuduk.core.skyworld

// "Su Döngüsü Macerası": the journey's steps, their questions and their scenes. The rules are in `WaterCycleEngine`.

/** The six steps of the drop's journey, in the order they happen. */
enum class WaterStage {
    EVAPORATION, RISING, CONDENSATION, CLOUD, RAIN, GROUND;

    val title: String
        get() = when (this) {
            EVAPORATION -> "Buharlaşma"
            RISING -> "Yükselme"
            CONDENSATION -> "Soğuma ve yoğuşma"
            CLOUD -> "Bulut oluşumu"
            RAIN -> "Yağış"
            GROUND -> "Yeryüzüne dönüş"
        }

    val question: WaterQuestion
        get() = when (this) {
            EVAPORATION -> WaterQuestion(
                prompt = "Güneş su birikintisini ısıtıyor. Sence damlamıza şimdi ne olur?",
                answer = WaterOption("evaporate", "Buharlaşır"),
                distractors = listOf(WaterOption("freeze", "Donar"), WaterOption("melt", "Erir"), WaterOption("condense", "Yoğuşur")),
                hint = "Isınan su, gözle görülmeyen bir gaza dönüşür.",
            )
            RISING -> WaterQuestion(
                prompt = "Damlamız artık su buharı. Ilık hava onu nereye götürür?",
                answer = WaterOption("up", "Yukarıya, gökyüzüne"),
                distractors = listOf(
                    WaterOption("underground", "Toprağın derinlerine"),
                    WaterOption("stay", "Hiçbir yere, hep aynı yerde kalır"),
                    WaterOption("sun", "Güneş'in yanına kadar"),
                ),
                hint = "Isınan hava hafifler ve yükselir.",
            )
            CONDENSATION -> WaterQuestion(
                prompt = "Yükseklerde hava daha soğuk. Su buharı soğuyunca ne olur?",
                answer = WaterOption("droplets", "Minik damlacıklara dönüşür"),
                distractors = listOf(WaterOption("vanish", "Yok olur"), WaterOption("warmer", "Daha çok ısınır"), WaterOption("smoke", "Dumana dönüşür")),
                hint = "Soğuk bir bardağın dışında beliren damlaları düşün.",
            )
            CLOUD -> WaterQuestion(
                prompt = "Milyonlarca minik damlacık bir araya gelince gökyüzünde ne görürüz?",
                answer = WaterOption("cloud", "Bulut"),
                distractors = listOf(WaterOption("rainbow", "Gökkuşağı"), WaterOption("star", "Yıldız"), WaterOption("smoke", "Duman")),
                hint = "Gökyüzündeki beyaz, pamuk gibi şekilleri düşün.",
            )
            RAIN -> WaterQuestion(
                prompt = "Damlacıklar birleşip büyür ve ağırlaşırsa ne olur?",
                answer = WaterOption("fall", "Yağmur olup yere düşer"),
                distractors = listOf(
                    WaterOption("higher", "Daha da yükseğe uçar"),
                    WaterOption("forever", "Havada sonsuza kadar kalır"),
                    WaterOption("dust", "Toza dönüşür"),
                ),
                hint = "Ağırlaşan damlalar havada kalamaz.",
            )
            GROUND -> WaterQuestion(
                prompt = "Damlamız yeryüzüne yaklaşıyor. Sence yolculuğu bundan sonra ne olur?",
                answer = WaterOption("again", "Toplanır ve yolculuk yeniden başlar"),
                distractors = listOf(
                    WaterOption("gone", "Tamamen yok olur"),
                    WaterOption("still", "Bir daha hiç yerinden kımıldamaz"),
                    WaterOption("sun", "Doğrudan Güneş'e gider"),
                ),
                hint = "Dünyadaki su kaybolmaz, yer değiştirir.",
            )
        }

    /** What to do with the pieces of this step. */
    val instruction: String
        get() = when (this) {
            EVAPORATION -> "Güneş ışınlarını suya sürükle ya da üstlerine dokun."
            RISING -> "Su buharını ılık hava kabarcıklarıyla sırayla yukarı taşı."
            CONDENSATION -> "Buhar parçacıklarını toz taneciğine götür."
            CLOUD -> "Damlacıkları bulutta bir araya getir."
            RAIN -> "Damlacıkları damlamıza kat; ağırlaşsın."
            GROUND -> "Damlamız nereye insin? Dereye, göle ya da toprağa dokun ya da damlayı oraya sürükle."
        }

    /** What just happened, said after the pieces are in place. */
    val explanation: String
        get() = when (this) {
            EVAPORATION -> "Buna buharlaşma denir. Su ısındıkça daha hızlı buharlaşır. Su buharı görünmez; burada görebilmen için çizdik."
            RISING -> "Ilık ve nemli hava yükselir. Yükseldikçe serinler."
            CONDENSATION -> "Buna yoğuşma denir. Damlacıklar havadaki çok küçük toz ve tuz taneciklerinin üzerinde oluşur."
            CLOUD -> "Bulutlar minik su damlacıklarından ya da buz kristallerinden oluşur. Bunlar öyle küçük ki havada süzülürler."
            RAIN -> "Buna yağış denir. Hava yeterince soğuksa yağış kar olarak da düşebilir."
            GROUND -> "Yağan su derelerde akar, göllerde toplanır, toprağa sızar. Sonra yeniden buharlaşır: su döngüsü budur."
        }

    val action: WaterAction
        get() = when (this) {
            EVAPORATION -> {
                val puddle = WaterSpot(0.55, 0.86) // the middle of the drawn puddle
                WaterAction.gather(
                    to = puddle, from = listOf(WaterSpot(0.16, 0.16), WaterSpot(0.50, 0.11), WaterSpot(0.85, 0.20)),
                    label = "Güneş ışını", destination = "suya",
                )
            }
            RISING -> WaterAction.climb(
                from = WaterSpot(0.50, 0.86),
                through = listOf(WaterSpot(0.74, 0.60), WaterSpot(0.30, 0.38), WaterSpot(0.62, 0.13)),
                label = "Su buharı",
            )
            CONDENSATION -> WaterAction.gather(
                to = WaterSpot(0.54, 0.37),
                from = listOf(WaterSpot(0.14, 0.14), WaterSpot(0.86, 0.13), WaterSpot(0.16, 0.60), WaterSpot(0.86, 0.64)),
                label = "Buhar parçacığı", destination = "toz taneciğine",
            )
            CLOUD -> WaterAction.gather(
                to = WaterSpot(0.52, 0.36),
                from = listOf(
                    WaterSpot(0.14, 0.13), WaterSpot(0.86, 0.12), WaterSpot(0.12, 0.58), WaterSpot(0.88, 0.57),
                    WaterSpot(0.54, 0.82),
                ),
                label = "Damlacık", destination = "buluta",
            )
            RAIN -> WaterAction.gather(
                to = WaterSpot(0.50, 0.55),
                from = listOf(WaterSpot(0.15, 0.20), WaterSpot(0.50, 0.12), WaterSpot(0.85, 0.20), WaterSpot(0.87, 0.64)),
                label = "Damlacık", destination = "damlamıza",
            )
            GROUND -> WaterAction.choose(
                from = WaterSpot(0.52, 0.16),
                among = listOf(
                    WaterSpot(0.17, 0.60) to "Dereye götür",
                    WaterSpot(0.52, 0.82) to "Göle götür",
                    WaterSpot(0.84, 0.68) to "Toprağa götür",
                ),
            )
        }
}

data class WaterOption(val id: String, val text: String)

data class WaterQuestion(
    val prompt: String,
    val answer: WaterOption,
    /** Three wrong ones; the gentler modes show the first two. */
    val distractors: List<WaterOption>,
    val hint: String,
)

/** A place in the scene: 0...1 from the left and from the top. */
data class WaterSpot(val x: Double, val y: Double)

/** One thing to carry from a place to a place: by dragging it, or by tapping it or its destination. */
data class WaterMove(
    val id: Int,
    val from: WaterSpot,
    val to: WaterSpot,
    /** What TalkBack calls the move. */
    val label: String,
)

data class WaterAction(
    val moves: List<WaterMove>,
    /** Only the first move not yet made can be made (the climb). */
    val isOrdered: Boolean,
    /** How many moves finish the step (the last one needs just one of its places). */
    val required: Int,
) {
    companion object {
        /** Several things to one place, in any order. */
        fun gather(to: WaterSpot, from: List<WaterSpot>, label: String, destination: String): WaterAction {
            val moves = from.mapIndexed { index, spot -> WaterMove(index, spot, to, "$label ${index + 1}: $destination taşı") }
            return WaterAction(moves, isOrdered = false, required = moves.size)
        }

        /** One thing through several places, one after the other. */
        fun climb(from: WaterSpot, through: List<WaterSpot>, label: String): WaterAction {
            var previous = from
            val moves = through.mapIndexed { index, place ->
                val move = WaterMove(index, previous, place, "$label: ${index + 1}. kabarcığa taşı")
                previous = place
                move
            }
            return WaterAction(moves, isOrdered = true, required = moves.size)
        }

        /** One thing to whichever place the player likes. */
        fun choose(from: WaterSpot, among: List<Pair<WaterSpot, String>>): WaterAction {
            val moves = among.mapIndexed { index, place -> WaterMove(index, from, place.first, place.second) }
            return WaterAction(moves, isOrdered = false, required = 1)
        }
    }
}

/** The cycle's four names, put in order at the end. */
enum class WaterStep(val raw: String) {
    EVAPORATION("evaporation"), CONDENSATION("condensation"), PRECIPITATION("precipitation"), COLLECTION("collection");

    val id: String get() = raw

    val title: String
        get() = when (this) {
            EVAPORATION -> "Buharlaşma"
            CONDENSATION -> "Yoğuşma"
            PRECIPITATION -> "Yağış"
            COLLECTION -> "Toplanma"
        }
}
