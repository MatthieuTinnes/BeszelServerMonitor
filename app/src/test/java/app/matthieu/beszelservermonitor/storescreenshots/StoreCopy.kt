package app.matthieu.beszelservermonitor.storescreenshots

/**
 * Marketing copy of the store screenshots. Headlines are split in two so the second half can be
 * set in the accent colour. Every claim must stay true of the app: check it when a feature changes.
 */
data class Headline(val plain: String, val accent: String)

data class FeatureCopy(val eyebrow: String, val headline: Headline, val subtitle: String)

data class Fact(val value: String, val label: String)

data class ClosingCopy(val headline: Headline, val facts: List<Fact>, val footer: String)

data class BannerCopy(val headline: Headline, val tagline: String)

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
        eyebrow = "01 · Parc",
        headline = Headline("Tout votre parc,\n", "d’un coup d’œil."),
        subtitle = "Chaque machine de votre hub Beszel, la plus urgente en tête.",
    ),
    charts = FeatureCopy(
        eyebrow = "02 · Graphiques",
        headline = Headline("Chaque métrique,\n", "en courbes."),
        subtitle = "CPU, mémoire, disques, réseau, températures et GPU, d’une heure à 30 jours.",
    ),
    containers = FeatureCopy(
        eyebrow = "03 · Conteneurs",
        headline = Headline("Chaque conteneur,\n", "sous les yeux."),
        subtitle = "Docker et Podman : CPU, mémoire, santé et journaux.",
    ),
    disks = FeatureCopy(
        eyebrow = "04 · Disques",
        headline = Headline("Repérez le disque fatigué\n", "avant la panne."),
        subtitle = "Santé S.M.A.R.T. et services systemd, machine par machine.",
    ),
    alerts = FeatureCopy(
        eyebrow = "05 · Alertes",
        headline = Headline("Une machine tombe ?\n", "Vous le savez."),
        subtitle = "Modifiez les règles du hub et soyez prévenu quand une machine tombe.",
    ),
    themes = FeatureCopy(
        eyebrow = "06 · Réglages",
        headline = Headline("Clair ou sombre,\n", "à votre couleur."),
        subtitle = "Deux thèmes, quatre accents, °C ou °F, octets ou bits.",
    ),
    closing = ClosingCopy(
        headline = Headline("Vos serveurs,\n", "dans la poche."),
        facts = listOf(
            Fact("0", "pub ou traqueur"),
            Fact("GPLv3", "libre et open source"),
            Fact("2", "langues, français et anglais"),
            Fact("4", "couleurs d’accent, en clair et en sombre"),
        ),
        footer = "Gratuit · Open source · Android 8+",
    ),
    banner = BannerCopy(
        headline = Headline("Votre hub Beszel, ", "dans la poche."),
        tagline = "Parc · Graphiques · Conteneurs · Alertes",
    ),
)

val EnglishCopy = StoreCopy(
    fleet = FeatureCopy(
        eyebrow = "01 · Fleet",
        headline = Headline("Your whole fleet,\n", "at a glance."),
        subtitle = "Every system of your Beszel hub, the most urgent first.",
    ),
    charts = FeatureCopy(
        eyebrow = "02 · Charts",
        headline = Headline("Every metric,\n", "charted."),
        subtitle = "CPU, memory, disks, network, temperatures and GPU, from one hour to 30 days.",
    ),
    containers = FeatureCopy(
        eyebrow = "03 · Containers",
        headline = Headline("Every container,\n", "in sight."),
        subtitle = "Docker and Podman: CPU, memory, health and logs.",
    ),
    disks = FeatureCopy(
        eyebrow = "04 · Disks",
        headline = Headline("Spot a failing disk\n", "before it fails you."),
        subtitle = "S.M.A.R.T. health and systemd services, system by system.",
    ),
    alerts = FeatureCopy(
        eyebrow = "05 · Alerts",
        headline = Headline("A server goes down?\n", "You know it."),
        subtitle = "Edit your hub’s alert rules and get notified when a system goes down.",
    ),
    themes = FeatureCopy(
        eyebrow = "06 · Settings",
        headline = Headline("Light or dark,\n", "your colour."),
        subtitle = "Two themes, four accents, °C or °F, bytes or bits.",
    ),
    closing = ClosingCopy(
        headline = Headline("Your servers,\n", "in your pocket."),
        facts = listOf(
            Fact("0", "ads or trackers"),
            Fact("GPLv3", "free and open source"),
            Fact("2", "languages, English and French"),
            Fact("4", "accent colours, in light and dark"),
        ),
        footer = "Free · Open source · Android 8+",
    ),
    banner = BannerCopy(
        headline = Headline("Your Beszel hub, ", "in your pocket."),
        tagline = "Fleet · Charts · Containers · Alerts",
    ),
)
