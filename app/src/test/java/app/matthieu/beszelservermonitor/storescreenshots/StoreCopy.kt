package app.matthieu.beszelservermonitor.storescreenshots

/**
 * Marketing copy of the store screenshots. Headlines are split in two so the second half can be
 * set in the accent colour; short facts are listed one by one and set apart by the app's thin rule.
 * Every claim must stay true of the app: check it when a feature changes.
 */
data class Headline(val plain: String, val accent: String)

data class FeatureCopy(val eyebrow: List<String>, val headline: Headline, val subtitle: String)

data class Fact(val value: String, val label: String)

data class ClosingCopy(val headline: Headline, val facts: List<Fact>, val footer: List<String>)

data class BannerCopy(val headline: Headline, val tagline: List<String>)

data class StoreCopy(
    val fleet: FeatureCopy,
    val charts: FeatureCopy,
    val containers: FeatureCopy,
    val disks: FeatureCopy,
    val alerts: FeatureCopy,
    val themes: FeatureCopy,
    val closing: ClosingCopy,
    val banner: BannerCopy,
)

val FrenchCopy = StoreCopy(
    fleet = FeatureCopy(
        eyebrow = listOf("01", "Parc"),
        headline = Headline("Tout votre parc,\n", "d’un coup d’œil."),
        subtitle = "Chaque machine de votre hub Beszel, la plus urgente en tête.",
    ),
    charts = FeatureCopy(
        eyebrow = listOf("02", "Graphiques"),
        headline = Headline("Chaque métrique,\n", "en courbes."),
        subtitle = "CPU, mémoire, disques, réseau, températures et GPU, d’une heure à 30 jours.",
    ),
    containers = FeatureCopy(
        eyebrow = listOf("03", "Conteneurs"),
        headline = Headline("Chaque conteneur,\n", "visible."),
        subtitle = "Docker et Podman : CPU, mémoire, santé et journaux.",
    ),
    disks = FeatureCopy(
        eyebrow = listOf("04", "Disques"),
        headline = Headline("Le disque fatigué,\n", "repéré à temps."),
        subtitle = "Santé S.M.A.R.T. et services systemd, machine par machine.",
    ),
    alerts = FeatureCopy(
        eyebrow = listOf("05", "Alertes"),
        headline = Headline("Une machine tombe ?\n", "Vous le savez."),
        subtitle = "Modifiez les règles du hub et soyez prévenu quand une machine tombe.",
    ),
    themes = FeatureCopy(
        eyebrow = listOf("06", "Réglages"),
        headline = Headline("Clair ou sombre,\n", "à votre couleur."),
        subtitle = "Deux thèmes, quatre accents, °C ou °F, octets ou bits.",
    ),
    closing = ClosingCopy(
        headline = Headline("Vos serveurs,\n", "dans la poche."),
        facts = listOf(
            Fact("0", "pub ou traqueur"),
            Fact("GPLv3", "libre et open source"),
            Fact("2", "permissions : Internet et notifications"),
            Fact("1", "seul serveur contacté : votre hub"),
        ),
        footer = listOf("Gratuit", "Open source", "Android 8+"),
    ),
    banner = BannerCopy(
        headline = Headline("Votre hub Beszel, ", "dans la poche."),
        tagline = listOf("Parc", "Graphiques", "Conteneurs", "Alertes"),
    ),
)

val EnglishCopy = StoreCopy(
    fleet = FeatureCopy(
        eyebrow = listOf("01", "Fleet"),
        headline = Headline("Your whole fleet,\n", "at a glance."),
        subtitle = "Every system of your Beszel hub, the most urgent first.",
    ),
    charts = FeatureCopy(
        eyebrow = listOf("02", "Charts"),
        headline = Headline("Every metric,\n", "charted."),
        subtitle = "CPU, memory, disks, network, temperatures and GPU, from one hour to 30 days.",
    ),
    containers = FeatureCopy(
        eyebrow = listOf("03", "Containers"),
        headline = Headline("Every container,\n", "in sight."),
        subtitle = "Docker and Podman: CPU, memory, health and logs.",
    ),
    disks = FeatureCopy(
        eyebrow = listOf("04", "Disks"),
        headline = Headline("Spot a failing disk\n", "before it fails you."),
        subtitle = "S.M.A.R.T. health and systemd services, system by system.",
    ),
    alerts = FeatureCopy(
        eyebrow = listOf("05", "Alerts"),
        headline = Headline("A server goes down?\n", "You know it."),
        subtitle = "Edit your hub’s alert rules and get notified when a system goes down.",
    ),
    themes = FeatureCopy(
        eyebrow = listOf("06", "Settings"),
        headline = Headline("Light or dark,\n", "your colour."),
        subtitle = "Two themes, four accents, °C or °F, bytes or bits.",
    ),
    closing = ClosingCopy(
        headline = Headline("Your servers,\n", "in your pocket."),
        facts = listOf(
            Fact("0", "ads or trackers"),
            Fact("GPLv3", "free and open source"),
            Fact("2", "permissions: internet and notifications"),
            Fact("1", "server contacted: your own hub"),
        ),
        footer = listOf("Free", "Open source", "Android 8+"),
    ),
    banner = BannerCopy(
        headline = Headline("Your Beszel hub, ", "in your pocket."),
        tagline = listOf("Fleet", "Charts", "Containers", "Alerts"),
    ),
)
