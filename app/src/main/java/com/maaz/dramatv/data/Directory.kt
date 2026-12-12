package com.maaz.dramatv.data

/**
 * A hand-picked directory of well-known official channels.
 *
 * Nothing here is trusted blindly: when you add one, the app confirms the channel's name and, unless the handle was
 * checked by hand ([handle] / [id] given), requires YouTube's verified badge. Look-alike re-upload channels are
 * therefore refused instead of being added.
 */
class Rec(
    val name: String,
    val about: String,
    /** Handle that was checked by hand (e.g. "@geonews"); null = find it through YouTube search + verified badge. */
    val handle: String? = null,
    /** Channel id (UC...) that was checked by hand. */
    val id: String? = null,
)

val DIRECTORY: Map<String, List<Rec>> = linkedMapOf(
    "Dramas" to listOf(
        Rec("ARY Digital HD", "ARY's flagship drama channel", id = "UC4JCksJF76g_MdzPVBJoC3Q"),
        Rec("HUM TV", "HUM Network dramas, full episodes", id = "UCEeEQxm6qc_qaTE7qTV5aLQ"),
        Rec("Har Pal Geo", "Geo Entertainment dramas", handle = "@harpalgeoofficial"),
        Rec("Geo Kahani", "Geo's second drama channel", handle = "@geokahani"),
        Rec("Green TV Entertainment", "Green Entertainment dramas"),
        Rec("Express TV", "Express Entertainment dramas"),
        Rec("ARY Zindagi", "Turkish and Pakistani serials in Urdu"),
        Rec("Aaj Entertainment", "Aaj TV dramas and shows"),
        Rec("HUM Sitaray", "HUM's second drama channel"),
        Rec("Urdu 1", "Urdu 1 dramas and serials"),
    ),
    "Cartoons" to listOf(
        Rec("Sesame Street", "Gentle, slow-paced lessons: letters, numbers, feelings, kindness", id = "UCuEgW3r4ytXwd9UfQySv_Nw"),
        Rec("Ms Rachel - Toddler Learning Videos", "Speech and language practice for babies and toddlers; calm pace"),
        Rec("Super Simple Songs - Kids Songs", "Simple songs with clear words, good for first English", id = "UCxG6Tbopv4XcHfem65bgFeg"),
        Rec("Mother Goose Club", "Nursery rhymes with real children, no flashing", id = "UC6zPzUJo8hu-5TzUk8IEC2Q"),
        Rec("Hey Bear Sensory", "Slow high-contrast sensory videos for babies"),
        Rec("Little Baby Bum - Nursery Rhymes & Kids Songs", "Classic nursery rhymes", id = "UCKAqou7V9FAWXpZd9xtOg3Q"),
        Rec("Numberblocks", "BBC counting and early maths, for ages 3+", id = "UC_qs3c0ehDvZkbiEbOj6Drg"),
        Rec("PBS KIDS", "Educational shows from PBS", id = "UCEk8T_HbKwM0PP9oQsGs9mw"),
        Rec("CBeebies", "BBC's pre-school channel", id = "UCF59R3Q5iPLX0F1S7BL09rw"),
        Rec("Khan Academy Kids", "Early learning stories and songs", id = "UC2ri4rEb8abnNwXvTjg5ARw"),
        Rec("Gecko's Garage - Trucks For Children", "Vehicles and learning, for ages 3+", id = "UCZzfOkvfLKdKYEWAZ_Vc0zg"),
        Rec("Baby Shark - Pinkfong Kids' Songs & Stories", "Songs and stories (livelier pace)", id = "UCDSNXsrYE1UKs3tAeT3e6PQ"),
    ),
    "News" to listOf(
        Rec("Geo News", "24/7 Pakistani news", handle = "@geonews"),
        Rec("ARY News", "24/7 Pakistani news", handle = "@arynewstvofficial"),
        Rec("SAMAA TV", "News and current affairs", handle = "@samaatv"),
        Rec("Express News", "Express News live and clips"),
        Rec("Dawn News", "Dawn's TV news"),
        Rec("Dunya News", "News and talk shows"),
        Rec("92 News HD", "News and talk shows"),
        Rec("BOL News", "BOL Network news"),
        Rec("Al Jazeera English", "International news"),
        Rec("BBC News", "International news"),
    ),
    "Sports" to listOf(
        Rec("Pakistan Super League", "PSL highlights and live"),
        Rec("Pakistan Cricket", "Official PCB channel"),
        Rec("ICC", "International Cricket Council"),
        Rec("ESPNcricinfo", "Cricket news, analysis, highlights"),
        Rec("A Sports", "ARY's sports channel"),
        Rec("HUM Sports", "HUM's sports channel"),
        Rec("PTV Sports", "PTV's sports channel"),
        Rec("Premier League", "Official Premier League channel"),
        Rec("UEFA", "Champions League and more"),
        Rec("UFC", "Official UFC channel"),
    ),
    "Vloggers" to listOf(
        Rec("BROTHERS VLOG", "Family vlogs", handle = "@itsbrothersvlog"),
        Rec("Ali Anas Khan", "Daily vlogs", handle = "@alianaskhan"),
        Rec("Chota Ali vlogs", "Family vlogs", handle = "@chotaalivlogs"),
        Rec("Ak Ultra", "Comedy and vlogs", handle = "@ak_ultra"),
        Rec("Ducky Bhai", "Pakistani gaming and vlogging star"),
        Rec("Irfan Junejo", "Lifestyle and travel vlogs"),
        Rec("Mooroo", "Comedy and lifestyle"),
        Rec("Village Food Secrets", "Village cooking vlogs"),
        Rec("Food Fusion", "Pakistan's biggest recipe channel"),
        Rec("Anaya Eshaal Family", "Family vlogs"),
    ),
    "Music" to listOf(
        Rec("Coke Studio Pakistan", "Coke Studio sessions"),
        Rec("Nescafe Basement", "Nescafe Basement sessions"),
        Rec("Atif Aslam", "Official artist channel"),
        Rec("Rahat Fateh Ali Khan", "Official artist channel"),
        Rec("Ali Zafar", "Official artist channel"),
        Rec("Asim Azhar", "Official artist channel"),
        Rec("Abida Parveen", "Official artist channel"),
        Rec("Sahir Ali Bagga", "Official artist channel"),
        Rec("ARY Musik", "ARY's music channel"),
        Rec("T-Series", "India's largest music label"),
    ),
)
