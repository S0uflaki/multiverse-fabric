# Multiverse (Fabric)

Quellcode und Fehlermeldungen: https://github.com/S0uflaki/multiverse-fabric · Lizenz: MIT

🇬🇧 [English version](README.en.md)

Mehrere Welten (Dimensionen) zur Laufzeit erstellen, laden und zwischen ihnen wechseln – wie das
Bukkit-Plugin *Multiverse-Core*, aber als Fabric-Mod. Minecraft 26.3, Java 25.

## Konzept

Eine **Welt** ist ein Set aus bis zu drei Dimensionen: `<name>` (Overworld), `<name>_nether` und `<name>_the_end`.
Sie teilen sich den Seed und sind per Portal verbunden: Nether-Portale führen in den Nether derselben Welt,
End-Portale ins End derselben Welt (und von dort zurück in deren Overworld). Die Vanilla-Dimensionen bilden die
Pseudo-Welt `vanilla`.

Welten gehören zu **Gruppen**. Welten einer Gruppe teilen sich den Spielerzustand, zwischen Gruppen ist er getrennt.
Getrennt werden (Aspekte): `inventory` (inkl. Rüstung), `enderchest`, `xp`, `health` (Leben, Hunger, Effekte),
`advancements` (Fortschritte), `recipes` (Rezeptbuch), `stats` (Statistiken), `spawn` (Bett-/Respawn-Punkt),
`moddata` (Daten anderer Mods am Spieler, z. B. Zusatz-Slots, Rucksäcke, Fabric-Attachments) und optional `gamemode`. Standard: jede Welt hat eine eigene Gruppe (Name = Weltname), `vanilla` ist eine Gruppe.
Wer in einer Multiverse-Gruppe ohne gültigen Spawnpunkt stirbt, respawnt in der Overworld seiner Welt.

## Befehle

Alle Befehle folgen dem Muster `/mv <bereich> <aktion> ...` mit den Bereichen `world`, `group`, `portal` und `config`. Sie brauchen
Op-Level Gamemaster; Ausnahme ist `/mv tp` (siehe Rechte unten). `/mv help [bereich]` zeigt diese Übersicht im Spiel.

**Welten (`/mv world ...`)**

| Befehl | Wirkung |
| --- | --- |
| `/mv world create <name> [normal\|nether\|end\|flat\|void] [seed] [all\|solo]` | Welt erstellen. `normal` bekommt standardmäßig Nether und End (`all`), die anderen Typen nur eine Dimension (`solo`). |
| `/mv world list` | Alle Welten mit Gruppe, Seed und Status |
| `/mv world info [name]` | Details einer Welt (Gruppe, Seed, Dimensionen, Spawn, Schwierigkeit, PvP, Hardcore, Status); ohne Namen die aktuelle Welt |
| `/mv world tp <dimension> [spieler]` (Kurzform `/mv tp`) | Teleport: `overworld`, `nether`, `end` oder jede Dimension einer Welt, z. B. `abenteuer`, `abenteuer_nether` |
| `/mv world load <welt>`, `/mv world unload <welt>` | Welt wieder laden bzw. aus dem Speicher nehmen. Entladene Welten behalten alle Daten, bleiben in der Liste (`[ENTLADEN]`) und nach einem Neustart entladen. Spieler darin kommen in die Vanilla-Welt. |
| `/mv world delete <name> [purge]` | Welt (alle Dimensionen) entladen und entfernen; mit `purge` auch die Daten löschen. Fragt vorher nach: mit `/mv confirm` (innerhalb von 30 Sekunden) bestätigen. |
| `/mv world rename <welt> <neu>` | Welt umbenennen (siehe unten) |
| `/mv world clone <welt> <neu>` | Welt kopieren (Dimensionen, Spawn, Gamerules, Zeit; eigene Gruppe, ohne Portale und Spielerdaten) |
| `/mv world reset <welt> [seed\|random]` | Welt neu erzeugen (mit Rückfrage): Gelände, Bauwerke und Entities werden gelöscht; Einstellungen, Portale, Gruppen und Spielerdaten bleiben. Ohne Seed entsteht dasselbe Gelände, mit `random` oder einem Seed ein neues |
| `/mv back` | Zurück zur Position vor dem letzten Teleport (Befehl, Portal, Reisepunkt). Nochmal eingeben wechselt zwischen den beiden Orten hin und her. Der Todesort wird nicht gemerkt. Die Position bleibt über Neustarts erhalten |
| `/mv config worldtitle [true\|false]` | Beim Weltwechsel den Weltnamen kurz über der Hotbar zeigen (Standard aus) |
| `/mv version` | Zeigt die Version des Mods und von Minecraft |
| `/mv menu` | Fenster mit einer Schaltfläche pro Welt, in die du darfst (Ops zusätzlich mit Nether und End); ein Klick teleportiert (auch für Spieler ohne Op-Recht) |
| `/mv world import [quelle] [name] [players] [hardcore] [seed=<zahl>]` | Spielstand importieren; ohne Angaben öffnet sich ein Dialog-Fenster (siehe unten) |
| `/mv world set <welt> access default\|everyone\|op\|players` | Wer die Welt per `/mv tp`, Menü und `/mv back` betreten darf: `default` (Ops oder Rechte-Knoten `multiverse:tp/<welt>`), `everyone`, `op`, `players` (Ops und die Liste aus `player add\|remove <spieler>`) |
| `/mv world set <welt> spawnprotection [radius\|off]` | Radius um den Welt-Spawn, in dem nur Ops Blöcke setzen und abbauen dürfen (wirkt nicht auf Explosionen, Flüssigkeiten und Kolben) |
| `/mv world set <welt> border [größe\|off]` | Weltgrenze für alle Dimensionen der Welt: Overworld und End um den Spawn, der Nether ein Achtel (Vanilla-Maßstab); ohne Wert zeigt es die aktuelle. Das normale `/worldborder` gilt ebenfalls nur für die Welt, in der du bist |
| `/mv world set <welt> difficulty <peaceful\|easy\|normal\|hard\|none>` | Schwierigkeit der Welt (überschreibt die Gruppe) |
| `/mv world set <welt> pvp <true\|false>` | PvP (Spieler gegen Spieler) der Welt; ist die Gamerule `pvp` |
| `/mv world set <welt> hardcore <true\|false>` | Hardcore für die Welt ein-/ausschalten (siehe unten) |
| `/mv world set <welt> spawn reset` | Welt-Spawn neu suchen. Manuell setzt man ihn mit `/setworldspawn` in der Welt. |
| `/mv world dead <welt>`, `/mv world revive <welt> <spieler>` | Gestorbene Spieler einer Hardcore-Welt anzeigen bzw. wiederbeleben |

**Gruppen (`/mv group ...`)**

| Befehl | Wirkung |
| --- | --- |
| `/mv group list`, `/mv group info <gruppe>` | Gruppen und ihre Welten |
| `/mv group add <gruppe> <welt>` | Welt in eine Gruppe verschieben (`vanilla` ist die Vanilla-Welt) |
| `/mv group remove <welt>` | Welt wieder in ihre eigene Gruppe |
| `/mv group rename <gruppe> <neu>` | Gruppe umbenennen (Spielerdaten, Spielart und Schwierigkeit ziehen mit) |
| `/mv group set <gruppe> gamemode <survival\|creative\|adventure\|spectator\|none>` | Feste Spielart: wird einmal beim Wechsel in die Gruppe gesetzt, ein OP kann sie danach frei ändern. Beim Verlassen gilt die Spielart der Zielgruppe bzw. der Server-Standard. |
| `/mv group set <gruppe> difficulty <peaceful\|easy\|normal\|hard\|none>` | Schwierigkeit für alle Multiverse-Welten einer Gruppe |

**Portale (`/mv portal ...`)**

| Befehl | Wirkung |
| --- | --- |
| `/mv wand` | Gibt die Multiverse-Wand (Holzaxt): Linksklick auf einen Block = Position 1, Rechtsklick = Position 2; auch für Reisepunkte |
| `/mv portal select pos1\|pos2` | Bereich auswählen (ohne Wand: an deiner Position); Linksklick auf einen Block = Position 1, Rechtsklick = Position 2. `pos1`/`pos2`: eigene Blockposition. |
| `/mv portal create <name> <ziel> [farbe]` | Portal aus der Auswahl erstellen; Ziel wie bei `/mv tp`; Farbe z. B. `cyan` (Standard), `purple`, `red` ... |
| `/mv portal list`, `info <name>`, `delete <name>`, `tp <name>` | Portale anzeigen, Details (Ziel, Zugang, Rechte-Knoten), entfernen, hinteleportieren |
| `/mv portal set <name> target <welt> [x y z]` | Ziel ändern: Spawn der Welt oder genaue Koordinaten |
| `/mv portal set <name> color <farbe>`, `name <neu>`, `area`, `access <everyone\|op\|players>` | Farbe, Name, Bereich (aus der aktuellen Auswahl) oder Zugang ändern |
| `/mv portal link <a> <b> [oneway]` | Zwei Portale verknüpfen (beide Richtungen, mit `oneway` nur a → b) |
| `/mv portal player <name> add\|remove <spieler>` | Spieler für die Zugangsstufe `players` erlauben/entfernen |

**Allgemein**

| Befehl | Wirkung |
| --- | --- |
| `/mv config language [auto\|de\|en]` | Sprache der Meldungen anzeigen/setzen (siehe unten) |
| `/mv config isolate [aspekt] [true\|false]` | Festlegen, was zwischen Gruppen getrennt wird (Standard: alles außer `gamemode`) |
| `/mv confirm` | Wartende Rückfrage bestätigen |
| `/mv help [bereich]` | Hilfe: Bereiche `world`, `group`, `portal`, `config`; normale Spieler sehen nur, was sie benutzen dürfen |

**Rechte für `/mv tp`:** Alle anderen Befehle brauchen Op-Level Gamemaster. `/mv tp <welt>` können normale Spieler für sich
selbst benutzen, wenn ein Rechte-Plugin (z. B. LuckPerms) ihnen einen Rechte-Knoten gibt: `multiverse:tp` (alle Welten) oder
`multiverse:tp/<dimension>` (eine Dimension, z. B. `multiverse:tp/erlebnis`). Ein ausdrückliches Verbot beim Welt-Knoten hat
Vorrang. Einen anderen Spieler teleportieren dürfen nur Ops.

`/multiverse` ist ein Alias für `/mv`. Welten stehen in `<welt>/multiverse/worlds.json`, Gruppen in `groups.json`,
Spielerzustände in `players/<gruppe>/`. Chunkdaten liegen unter `<welt>/dimensions/multiverse/<name>`.

Schwierigkeit: Welt vor Gruppe vor Server-Einstellung (`/difficulty`). Die Vanilla-Dimensionen behalten immer die
Server-Schwierigkeit. Hardcore-Welten bleiben `hard`.

## Spielstand importieren

Lege den Spielstand-Ordner in den Ordner `import/` im Serververzeichnis (der Mod legt ihn beim Start an) oder direkt neben den
Weltordner. Dann gibt es zwei Wege:

**Dialog-Fenster:** `/mv world import` ohne Angaben öffnet ein Fenster mit Auswahlliste der gefundenen Spielstände, Namensfeld und
Haken für die Spielerdaten. Es wird serverseitig angezeigt, Spieler brauchen den Mod nicht.

**Befehl:**

```
/mv world import mein_spielstand abenteuer players
```

Der Mod kopiert Overworld, Nether und End in die neue Welt, liest den **Seed** aus dem Spielstand (sonst `seed=<zahl>` angeben)
und übernimmt mit `players` die Spielerdaten (Inventar, Fortschritte, Statistiken, Rezepte, Spawn) in die Gruppe der neuen Welt.
Das Kopieren läuft im Hintergrund. Pfade mit `/` müssen in Anführungszeichen stehen und innerhalb des Serververzeichnisses liegen.

Nicht übernommen werden Welt-Einstellungen aus der `level.dat` (Spawn, Gamerules, Zeit, Wetter): Die neue Welt bekommt Gamerules
und Zeit von der Vanilla-Welt, den Spawn setzt du mit `/setworldspawn`. Spielerdaten passen nur zu Spielern mit derselben UUID.
Alte Spielstände (vor 26.x) werden im alten Ordnerformat erkannt, das ist aber ungetestet.

**Zip-Datei, Download-Link, Paper-Server:** Als Quelle geht auch eine Zip-Datei im Serververzeichnis oder ein Link auf eine
Zip-Datei (`/mv world import "https://beispiel.de/welt.zip" abenteuer players`). Der Mod lädt und entpackt sie im Hintergrund
(Limit 4 GB Download, 8 GB entpackt) und findet den Spielstand darin selbst. Ein Paper-/Spigot-Ordner mit `world`,
`world_nether` und `world_the_end` wird ebenfalls erkannt.

## Leere Welten automatisch entladen

Damit viele Welten keinen Arbeitsspeicher im Leerlauf kosten, werden **leere Welten nach 5 Minuten entladen**
(`/mv config autounload <minuten>`, `0` = aus). Beim Betreten per `/mv tp`, Portal oder Reisepunkt wird die Welt
**automatisch geladen** (`/mv config autoload false` schaltet das ab). Eine Welt, in der ein Spieler zuletzt war, bleibt geladen,
damit er sich dort wieder anmelden kann.

## Temporäre Welten (Minigames, Events)

`/mv world temp create [name] [typ] [seed]` legt eine Welt mit eigener Gruppe an, die **beim Beenden des Servers gelöscht** wird.
Wer sie aus einer normalen Welt betritt, dessen Herkunftsort wird gemerkt: `/mv world temp leave [spieler]`, `/mv world temp delete <name>`
und das Löschen beim Neustart bringen ihn mit seinem Inventar dorthin zurück (das Inventar bleibt ohnehin in der eigenen Gruppe).

## Einstellungen pro Welt

Jede Multiverse-Welt hat eigene **Gamerules** (u. a. Mob-Spawning), ein eigenes **Wetter** und eine eigene **Uhr**
(Tageszeit). Eine neue Welt übernimmt Gamerules und Zeit einmalig von der Vanilla-Welt. Die Dimensionen einer Welt
(Overworld, Nether, End) teilen sich Gamerules und Uhr. Die Vanilla-Dimensionen behalten die globalen Einstellungen.

`/setworldspawn` setzt den Spawn der Welt, in der du den Befehl eingibst (gilt für Teleport, Respawn und Portale der
Overworld; ein Spawn im Nether oder End gilt nur dort). Jede Welt bekommt automatisch einen Spawn: beim Erstellen und Importieren sowie bei bestehenden Welten, sobald sie benutzt werden
(Spielerbeitritt, Teleport). Der gefundene Punkt wird gespeichert und bleibt stabil.

PvP, Mob-Spawning, `keep_inventory`, `mob_griefing` und alle anderen Gamerules sind pro Welt einstellbar. Für PvP gibt es
zusätzlich `/mv world set <welt> pvp true|false`.

Die normalen Befehle wirken auf die Welt, in der sie ausgeführt werden, z. B. von der Konsole aus:

```
/execute in multiverse:abenteuer run gamerule spawn_mobs false
/execute in multiverse:abenteuer run time set midnight
/execute in multiverse:abenteuer run weather rain
```

Im Spiel genügt es, die Befehle in der jeweiligen Welt einzugeben. Gespeichert wird im Datenordner der Overworld der Welt
(`game_rules.dat`, `world_clocks.dat`, `weather.dat`). Die Schwierigkeit stellst du mit `/mv group set <gruppe> difficulty` bzw. `/mv world set <welt> difficulty` ein.

## Umbenennen

`/mv world rename <alt> <neu>` benennt eine Welt samt Nether und End um. Spieler darin werden kurz in die Vanilla-Welt gebracht,
die Welt wird entladen, ihre Ordner verschoben und unter dem neuen Namen wieder geladen; danach kehren die Spieler an dieselbe
Stelle zurück. Mit angepasst werden die Gruppe (bei Standard-Gruppe samt Spielerdaten), eigene Portale (Lage und Ziele), der
Welt-Spawn und Dimensionsnamen in den gespeicherten Spielerdaten (Spawnpunkt, Todesposition). Nicht angepasst werden Karten und
Lodestone-Kompasse, die auf die alte Welt zeigen. Die Vanilla-Welt lässt sich nicht umbenennen.

## Hardcore pro Welt

`/mv world set <welt> hardcore true` macht eine Welt zur Hardcore-Welt (auch beim Import: Haken im Dialog bzw. Option `hardcore`):
Die Schwierigkeit dort ist immer `hard`, und wer in dieser Welt stirbt, kann dort nur noch zuschauen (Zuschauermodus). Die Liste der
Toten wird gespeichert und gilt auch nach einem Neustart. In anderen Welten spielt der Spieler normal weiter; verlässt er die
Hardcore-Welt, bekommt er seine normale Spielart zurück. Ein Op kann ihn mit `/mv world revive <welt> <spieler>` wiederbeleben.
Ausschalten (`false`) leert die Todesliste. Die Herz-Anzeige im Hardcore-Stil passt sich beim Betreten der Welt sofort an, aber nur mit dem Mod auf dem Client. Ohne Client-Mod
bleiben die Herzen normal: Ein Server kann dem Client das Hardcore-Flag nach dem Beitritt nicht mehr ändern. Die Hardcore-Regeln
(Zuschauermodus nach dem Tod, Schwierigkeit `hard`) gelten trotzdem.

## Client-Mod optional

Standardmäßig sind Portale **echte Blöcke** (Textur, Schwindel-Effekt und Partikel wie beim Nether-Portal, in 16 Farben). Dafür muss der
Mod auf Server **und** Client installiert sein. Soll der Mod auf dem Client **nicht nötig** sein, setze in `config/multiverse.json`
(auf dem Server, bzw. im Spiel bei Einzelspieler):

```
{ "portalBlock": false }
```

und starte neu. Dann trägt der Mod keinen Block ein, und **Spieler ohne den Mod können beitreten**. Portale werden dann mit farbigen
Partikeln gezeigt, und wer hineinläuft, wird sofort teleportiert (ohne Wartezeit und ohne Schwindel-Effekt). Alles andere
(Welten, Gruppen, Befehle, Menü, Reisepunkte, Import, Zugang, Weltgrenze ...) funktioniert ohne Client-Mod. Nur die Hardcore-Herzen bleiben
ohne Client-Mod normal (siehe Tabelle). Beim Wechsel der Einstellung verschwinden bereits gesetzte Portalblöcke
beim Laden der Chunks; mit `true` werden sie wieder gesetzt.

**Unterschied mit und ohne Client-Mod:**

| | Mit Client-Mod (`portalBlock: true`, Standard) | Ohne Client-Mod (`portalBlock: false`) |
|---|---|---|
| Spieler ohne Mod können beitreten | nein | ja |
| Portal-Darstellung | echter Block, Netherportal-Look in 16 Farben | farbige Partikel |
| Betreten eines Portals | Wartezeit und farbiger Schwindel-Effekt | sofortiger Teleport |
| Hardcore-Herzen | wechseln sofort beim Betreten der Welt | bleiben normal (die Hardcore-Regeln gelten trotzdem) |
| Welten, Gruppen, Befehle, Menü, Reisepunkte, Import, Zugang, Weltgrenze | funktionieren | funktionieren |

## Eigene Portale

Der gewählte Quader wird mit einem eigenen, animierten Portalblock in 16 Farben (wie das Nether-Portal) und farbigen
Partikeln dargestellt. **Dafür muss der Mod auf Server und Client installiert sein.** Wer ihn betritt, wird in die
Zielwelt teleportiert und erst nach dem Verlassen des Portals erneut. Ziele können der Spawn einer Welt, genaue
Koordinaten oder ein anderes Portal sein.

**Wie bei einem Nether-Portal:** Wer in ein Portal tritt, bekommt den Schwindel-Effekt mit der Textur des Portals in dessen Farbe und wird nach der üblichen Wartezeit teleportiert (Standard 4 Sekunden, im Kreativmodus sofort). Die Wartezeit stellst du pro Welt mit den Spielregeln `players_nether_portal_default_delay` und `players_nether_portal_creative_delay` ein. Dafür muss der Mod auch auf dem Client installiert sein.

**Rechte:** Jedes Portal hat die Zugangsstufe `everyone` (Standard), `op` oder `players` (Ops und Spieler aus der Liste).
Zusätzlich fragt der Mod den Rechte-Knoten `multiverse:portal/<name>` über die Fabric-Rechte-Schnittstelle ab. Ein Rechte-Plugin
wie LuckPerms kann damit einzelnen Spielern oder Gruppen den Zugang erlauben oder verbieten, und sein Eintrag hat Vorrang. Am besten wählst du einen Durchgang, der in
einer Richtung nur einen Block dick ist (z. B. 3x3x1).

## Reisepunkte

Neben Portalen kann man mit **Schildern, Knöpfen, Hebeln und Item-Rahmen** (z. B. mit einer Karte) reisen. Das
funktioniert wie bei Portalen für das Ziel (Welt, Koordinaten, anderes Portal oder anderer Reisepunkt) und den Zugang.

1. `/mv wand` und mit der Holzaxt das Schild, den Knopf, den Hebel oder den Rahmen anklicken.
2. `/mv travel create <name> <welt> [x y z]` legt den Reisepunkt an.
3. Spieler benutzen ihn mit Rechtsklick. Der Hebel schaltet kurz um und springt nach einer Sekunde von selbst zurück auf aus.
   Wer schleicht, verhält sich wie Vanilla (Schild bearbeiten, Hebel schalten, ohne zu reisen).

Gebundene Schilder, Knöpfe, Hebel und Rahmen können Spieler ohne Op-Recht nicht abbauen. Wird ein Reisepunkt kaputt
(Block abgebaut, Rahmen entfernt), zeigt `/mv travel list` ihn als `DEFEKT` an. Befehle: `/mv travel list`, `info`,
`delete`, `tp`, `set <name> target|portal|travel|name|access`, `player <name> add|remove <spieler>`.
Rechte-Knoten: `multiverse:travel/<name>`.

## Updates und Sicherung

Im Ordner `multiverse/` des Weltordners legt der Mod eine `meta.json` mit der Mod- und Datenversion an. Wechselt die Mod-Version,
kopiert er vor dem Laden alle JSON-Dateien (Welten, Gruppen, Portale, Reisepunkte, Einstellungen) nach
`multiverse/backup/<alte-version>-<zeit>/`; die letzten fünf Sicherungen bleiben. Stammen die Daten von einer neueren Version, steht
eine Warnung im Log. Die Weltdaten selbst (Chunks) sichert der Mod nicht: dafür gilt das übliche Backup deines Servers.

## Sprache

Meldungen gibt es auf Deutsch und Englisch. `/mv config language auto` (Standard): Spieler bekommen die Sprache ihres Clients
(Deutsch bei deutscher Client-Sprache, sonst Englisch), die Konsole Deutsch. `/mv config language de` bzw. `en` erzwingt eine Sprache für
alle. Die Einstellung steht in `<welt>/multiverse/config.json`. Übersetzt wird anhand der Tabelle
`src/main/resources/data/multiverse/lang/en.json`; fehlt ein Eintrag, bleibt der deutsche Text stehen.

## Bauen / Testen

```bash
./gradlew build        # JAR: build/libs/multiverse-0.18.0.jar
./gradlew runServer    # Test-Server (vorher run/eula.txt mit eula=true anlegen)
```

Voraussetzung: JDK 25.
