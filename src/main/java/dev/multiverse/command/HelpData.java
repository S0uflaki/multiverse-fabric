package dev.multiverse.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Inhalt von /mv help (deutsche Quelltexte; die englische Fassung kommt aus der Uebersetzungstabelle). */
final class HelpData {
	record Entry(String usage, String description) {}

	record Section(String summary, List<Entry> entries) {}

	static final Map<String, Section> SECTIONS = new LinkedHashMap<>();

	static {
		SECTIONS.put("world", new Section("Welten erstellen, laden, loeschen, kopieren, importieren und einstellen", List.of(
			new Entry("/mv world create <name> [type] [seed] [all|solo]", "Welt mit Nether und End erstellen"),
			new Entry("/mv world list", "Alle Welten mit Gruppe, Seed und Status anzeigen"),
			new Entry("/mv world info [name]", "Details einer Welt (ohne Namen: deine aktuelle Welt)"),
			new Entry("/mv world tp <dimension> [player]  (Kurzform: /mv tp)", "Zu einer Welt teleportieren (Spieler brauchen das Recht multiverse:tp)"),
			new Entry("/mv world load <world>  /  /mv world unload <world>", "Welt wieder laden bzw. aus dem Speicher nehmen"),
			new Entry("/mv world delete <name> [purge]", "Welt entfernen (mit Rueckfrage; purge loescht auch die Daten)"),
			new Entry("/mv world rename <world> <new>", "Welt umbenennen"),
			new Entry("/mv world reset <world> [seed|random]", "Welt neu erzeugen (Rueckfrage); Einstellungen, Portale und Gruppen bleiben"),
			new Entry("/mv back", "Zurueck zur Position vor dem letzten Teleport (Befehl, Portal, Reisepunkt); nochmal wechselt hin und her"),
			new Entry("/mv version", "Zeigt die Version des Mods und von Minecraft"),
			new Entry("/mv menu", "Fenster mit allen Welten zum Anklicken (auch fuer Spieler ohne Op-Recht)"),
			new Entry("/mv world clone <world> <new>", "Welt kopieren"),
			new Entry("/mv world import [source] [name] [players] [hardcore]", "Spielstand importieren (ohne Angaben: Dialog-Fenster)"),
			new Entry("/mv world set <world> difficulty <value>", "Schwierigkeit der Welt (ueberschreibt die Gruppe)"),
			new Entry("/mv world set <world> access default|everyone|op|players", "Wer die Welt per /mv tp, Menue und /mv back betreten darf"),
			new Entry("/mv world set <world> player add|remove <player>", "Spieler fuer die Zugangsstufe players erlauben oder entfernen"),
			new Entry("/mv world set <world> spawnprotection [radius|off]", "Radius um den Welt-Spawn, in dem nur Ops bauen duerfen (aus = kein Schutz)"),
			new Entry("/mv world set <world> border [size|off]", "Weltgrenze fuer alle Dimensionen der Welt (um den Spawn; Nether ein Achtel); ohne Wert anzeigen"),
			new Entry("/mv world set <world> pvp <true|false>", "PvP der Welt ein- oder ausschalten"),
			new Entry("/mv world set <world> hardcore <true|false>", "Hardcore fuer die Welt ein- oder ausschalten"),
			new Entry("/mv world set <world> spawn reset", "Welt-Spawn neu suchen (setzen: /setworldspawn in der Welt)"),
			new Entry("/mv world temp create [name] [type] [seed]", "Temporaere Welt (Minigames, Events): eigene Gruppe, wird beim Beenden des Servers geloescht"),
			new Entry("/mv world temp leave [players]  /  delete <name>", "Spieler zum Herkunftsort zurueckschicken bzw. die temporaere Welt loeschen"),
			new Entry("/mv world dead <world>", "Gestorbene Spieler einer Hardcore-Welt anzeigen"),
			new Entry("/mv world revive <world> <player>", "Spieler in einer Hardcore-Welt wiederbeleben"),
			new Entry("", "Gamerules, Zeit und Wetter gelten pro Welt: Befehle in der jeweiligen Welt ausfuehren (/gamerule, /time, /weather).")
		)));
		SECTIONS.put("group", new Section("Gruppen: wer sich Inventar, Fortschritte usw. teilt", List.of(
			new Entry("/mv group list", "Gruppen und ihre Welten anzeigen"),
			new Entry("/mv group info <group>", "Details einer Gruppe"),
			new Entry("/mv group add <group> <world>", "Welt in eine Gruppe verschieben (Spielerzustand wird geteilt)"),
			new Entry("/mv group remove <world>", "Welt wieder in ihre eigene Gruppe setzen"),
			new Entry("/mv group rename <group> <new>", "Gruppe umbenennen"),
			new Entry("/mv group set <group> gamemode <mode>", "Feste Spielart beim Betreten (none = aus)"),
			new Entry("/mv group set <group> difficulty <value>", "Schwierigkeit fuer alle Welten der Gruppe")
		)));
		SECTIONS.put("portal", new Section("Eigene Portale zwischen Welten", List.of(
			new Entry("/mv wand", "Multiverse-Wand (Holzaxt) holen: Linksklick = Position 1, Rechtsklick = Position 2"),
			new Entry("/mv portal select pos1|pos2", "Bereich auswaehlen (Holzaxt: Linksklick = Position 1, Rechtsklick = Position 2)"),
			new Entry("/mv portal create <name> <target> [color]", "Portal aus der Auswahl erstellen"),
			new Entry("/mv portal list  /  info <name>  /  delete <name>  /  tp <name>", "Portale anzeigen, Details ansehen, entfernen, hinteleportieren"),
			new Entry("/mv portal set <name> target <world> [x y z]", "Ziel aendern (Spawn der Welt oder Koordinaten)"),
			new Entry("/mv portal set <name> color|name|area|access <value>", "Farbe, Name, Bereich (aus der Auswahl) oder Zugang aendern"),
			new Entry("/mv portal link <a> <b> [oneway]", "Zwei Portale verknuepfen"),
			new Entry("/mv portal player <name> add|remove <player>", "Spieler fuer die Zugangsstufe players erlauben oder entfernen")
		)));
		SECTIONS.put("travel", new Section("Reisepunkte: Schild, Knopf, Hebel oder Kartenrahmen teleportiert", List.of(
			new Entry("/mv wand", "Wand holen; Schild, Knopf, Hebel oder Item-Rahmen damit anklicken (waehlt ihn aus)"),
			new Entry("/mv travel create <name> <world> [x y z]", "Ausgewaehlten Block/Rahmen als Reisepunkt anlegen"),
			new Entry("/mv travel list  /  info <name>  /  delete <name>  /  tp <name>", "Reisepunkte anzeigen, Details, entfernen, hinteleportieren"),
			new Entry("/mv travel set <name> target <world> [x y z]", "Ziel aendern (Spawn der Welt oder Koordinaten)"),
			new Entry("/mv travel set <name> portal <portal>  /  travel <other-point>", "Ziel auf ein Portal oder einen anderen Reisepunkt setzen"),
			new Entry("/mv travel set <name> name|access <value>", "Name oder Zugang aendern"),
			new Entry("/mv travel player <name> add|remove <player>", "Spieler fuer die Zugangsstufe players erlauben oder entfernen")
		)));
		SECTIONS.put("config", new Section("Allgemeine Einstellungen, Rueckfragen und Hilfe", List.of(
			new Entry("/mv config language [auto|de|en]", "Sprache der Meldungen anzeigen oder setzen"),
			new Entry("/mv config autounload [minutes]", "Leere Welten nach so vielen Minuten automatisch entladen (0 = aus, Standard 5)"),
			new Entry("/mv config autoload [true|false]", "Entladene Welten beim Betreten (tp, Portal, Reisepunkt) automatisch laden"),
			new Entry("/mv config worldtitle [true|false]", "Beim Weltwechsel den Weltnamen kurz ueber der Hotbar zeigen (Standard aus)"),
			new Entry("/mv config isolate [aspect] [true|false]", "Festlegen, was zwischen Gruppen getrennt wird"),
			new Entry("/mv confirm", "Wartende Rueckfrage bestaetigen"),
			new Entry("/mv help [section]", "Diese Hilfe anzeigen")
		)));
	}

	private HelpData() {}
}
