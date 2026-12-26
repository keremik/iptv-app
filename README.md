# IPFLIX

IPTV-App für Android TV (Xtream Codes), gestaltet wie ein Streamingdienst. Abgestimmt auf den
Xiaomi TV Stick 4K (Android TV 11), läuft aber auf jedem Android-TV-Gerät ab Android 5.
Jeder meldet sich mit den Zugangsdaten seines eigenen Anbieters an. Die App läuft komplett auf dem
Gerät und braucht keinen fremden Server.

**Download:** in der App „Downloader“ auf dem Stick `keremik.github.io/iptv-app/tv.apk` eintippen.

## Funktionen

- **Startseite wie bei Netflix:** nur Filme und Serien. Titelbild, Weiterschauen (Filme ab 20 Minuten),
  Empfehlungen nach Sehgewohnheiten, Meine Liste, Suche (auch per Sprache über das Mikrofon-Symbol).
- **Live-TV:** Senderlogos, Varianten (4K, Full HD, HD, HEVC …) beste zuerst, Programm (EPG) im Player.
  - **OK** öffnet die Senderliste, oben steht der vorherige Sender. **Hoch/runter** schaltet um.
  - Zifferntasten wählen die Sendernummer, die Taste „Vorheriger Sender“ springt zurück.
  - **Verpasst? Zurückschauen:** Bei Sendern mit Archiv beim Anbieter verpasste Sendungen der letzten Tage
    von Anfang an schauen.
- **Filme und Serien:** links/rechts 10 Sekunden (halten = schneller), OK Pause, runter in die Knöpfe
  (Zeitbalken, CC = Untertitel, Zahnrad = Tonspur und Schlaf-Timer). Untertitel sind anfangs aus.
  - **Nächste Folge:** im Abspann (je nach Länge 45 bis 100 Sekunden vor Ende) erscheint der Knopf „Nächste Folge“ mit Countdown. OK startet sie sofort,
    sonst endet die Folge ganz normal (kein automatisches Weiterspringen). „Abspielen“ bei einer Serie macht mit der
    nächsten ungesehenen Folge weiter.
  - **Intro überspringen:** Springt man in zwei Folgen einer Serie an derselben Stelle vorwärts, merkt sich die App das
    Intro und zeigt dort ab dann „Intro überspringen“.
  - **Schlaf-Timer** (Zahnrad): 30/60/90/120 Minuten; eine Minute vorher Warnung, jede Taste verlängert um 15 Minuten.
- **Lieblingsverein:** nächstes Spiel nur mit den Sendern, auf denen es wirklich läuft (TheSportsDB, Programm des
  Anbieters, `app-ui/broadcast.json`). Keine Vereins-, Nachrichten- oder sonstigen Sportsender mehr. Feste Regeln für
  2026/27, falls weder die Recherche noch das Programm den Sender nennen: Süper Lig → beIN Sports 1, Europapokal → TRT 1
  (ab 2027/28 Exxen, dann nur noch per Programm), Türkiye Kupası → ATV oder A Spor. Im Programm zählen nur Sendungen beim
  Rechteinhaber (z. B. bei Ligaspielen nur beIN Sports, nicht beIN Sports Haber).
- **Flüssig und ausfallsicher:**
  - Im Hintergrund (Home-Taste, Fernseher aus) gibt Live die Verbindung zum Anbieter frei und verbindet beim Zurückkommen neu.
  - Live startet mit 2,5 s Polster, kurze Aussetzer des Anbieters bleiben unsichtbar.
  - Steht die Leitung 3 s still, wird sofort neu verbunden.
  - Fällt ein Sender aus, wechselt die App automatisch auf eine gleichwertige Variante.
  - Ohne Internet wartet sie und spielt weiter, sobald es zurück ist.
- **Schnellstart:** Die Listen des Anbieters werden auf dem Gerät gespeichert. Die App startet sofort mit dem
  letzten Stand und aktualisiert im Hintergrund: bei jedem Start, beim Einschalten des Fernsehers (wenn der letzte
  Stand älter als 10 Minuten ist) und alle 6 Stunden. Ist das WLAN beim Einschalten noch nicht da, versucht sie es erneut.
- **Stabil:** Beendet Android die Oberfläche (z. B. bei knappem Speicher), baut die App sie neu auf statt abzustürzen.
- **Beste Variante, automatisch:** Der Player misst bei Live-Sendern Auflösung, Bildrate, Datenrate, Hänger und verlorene
  Bilder („Empfangen: 1080p · 50 fps …“ oben im Player). Beim Abspielen und Umschalten nimmt die App automatisch die beste
  Variante desselben Senders, die flüssig läuft (gestörte und hakende zählen nicht, „Maximale Auflösung“ gilt). Beim
  Umschalten kommt jeder Sender nur einmal vor.
- **Senderstatus (Ampel):** Punkt am Sender, grün = läuft flüssig, gelb = hakt manchmal, rot = gestört. Aus der Erfahrung
  beim Schauen und einer kurzen Prüfung im Hintergrund (Auswahl bleibt 1 s auf einem Sender: er und die zwei daneben werden
  4 s lang ohne Bild geöffnet; nur wenn nichts läuft, nie mehr als eine Verbindung, höchstens 40 Prüfungen in 10 Minuten).
- **Ton-Versatz und Ton-Test:** Einstellungen → Ton-Versatz. Der Ton-Test zeigt Blitz und Piepton exakt gleichzeitig
  und die Messung des Players; mit links/rechts in 10-ms-Schritten (hoch/runter 50 ms) nachstellen.
- **Trailer suchen:** in den Film- und Seriendetails. Öffnet die YouTube-Suche in der Sprache des Films („… trailer deutsch“
  bzw. „… fragman“) in der App. Die Fernbedienung wählt die Videos direkt (roter Rahmen, Pfeile in alle Richtungen, nach
  unten werden weitere Treffer nachgeladen); OK spielt das Video im Vollbild (OK Pause/Weiter, ◀ ▶ 10 Sekunden), Zurück
  führt zur Trefferliste und dann zu IPFLIX. Hoch bis ins Suchfeld, OK öffnet die Tastatur für eine andere Suche.
  Automatisch gewählte Trailer gibt es nicht mehr (die vom Anbieter und von TMDB waren oft Kritiken oder englisch).
- **Flüssige Bedienung auch auf schwachen Sticks:** Die Fernbedienung sucht das nächste Ziel nur in der Nachbarschaft
  (aktuelle und nächste Reihe), schnelles Drücken springt ohne Scroll-Animation, gehaltene Tasten höchstens alle 70 ms,
  neue Reihen werden einzeln pro Bild nachgebaut, Gruppierung und Sortierung der Listen werden gemerkt.
  „Darstellung: Automatisch“ nutzt bis 2,5 GB Arbeitsspeicher (z. B. Xiaomi TV Stick 4K) die sparsame Darstellung.
- **Bedienung wie Netflix auf dem Fernseher:** Oben zeigt ein Info-Bereich den ausgewählten Titel (großes Bild, Titel,
  Bewertung, Jahr, Laufzeit, Genre, Beschreibung, Hinweise wie „Platz 3 heute“, „Neu“, „Weiterschauen“). Die ausgewählte
  Reihe steht immer direkt darunter, die ausgewählte Kachel immer links; hoch/runter springt von Reihe zu Reihe, hoch ins
  Menü landet auf dem aktuellen Reiter. Zurück führt aus den Reihen erst nach oben ins Menü. Details als Vollbild,
  Startanimation, Bilder blenden sanft ein.
- **Serien-Fortschritt:** „Weiterschauen“ zeigt Staffel/Folge und Restzeit („S2 F3 · noch 30 Min.“), der Info-Bereich
  dazu Folgentitel und -handlung. In den Seriendetails haben gesehene Folgen einen Haken („✓ Gesehen“), die angefangene
  Folge ist rot markiert („Hier weiterschauen · noch 30 Min.“), sonst die nächste („Als Nächstes“); vollständig gesehene
  Staffeln haben einen Haken in der Auswahl. Der Knopf heißt „Weiterschauen: S2 F3“ bzw. „Abspielen: S2 F4“, und runter
  in die Folgenliste landet direkt auf dieser Folge. Bisher geschaute Serien: alles vor der aktuellen Folge gilt als gesehen.
- **Neu in 5.9: Spulen im Vollbild, kein blauer Schatten, schnelles Tippen ohne Stau.**
  - Links und rechts antippen spult, ohne die Zeitleiste zu öffnen: Es erscheinen nur kurz die Sekunden, das Video läuft im
    Vollbild weiter. Mehrere schnelle Drücke ergeben einen einzigen Sprung. Die Zeitleiste kommt nur bei gehaltener Taste dazu.
  - Auf der Zeitleiste liegt nur noch unten ein leichter, neutraler Schatten statt des dunkelblauen.
  - Tasten haben Vorrang: Suche, Listenabgleich und Genres arbeiten in kleinen Stücken und warten, solange gedrückt wird. Die
    Suche startet, sobald beim Tippen kurz Pause ist; eine überholte Suche bricht ab.
  - Mehrfach schnell Zurück gedrückt geht es nie über die erste Seite hinaus.
- **Neu in 5.8: nur Neues vorn, mehr Treffer in den Genres, Hinweis bei fehlendem WLAN, großer Durchlauf durch alles.**
  - In den Reihen stehen vorn nur Titel der letzten 6 Jahre, das Beliebteste und am besten Bewertete zuerst. Älteres steht
    unter „Alle … ›“ am Ende der Reihe.
  - Bei Serien zählt die neueste Folge, nicht die erste: Eine Serie von 2005, die noch läuft, gehört dazu. Auch angezeigt
    wird das Jahr der neuesten Folge.
  - Weniger bekannte Titel fehlen nicht mehr in den Genres (z. B. türkische Kriegsfilme): Die App fragt die letzten 6 Jahre
    gründlich ab und sucht danach jeden noch nicht erkannten neuen Titel einzeln. Startet der Stick mittendrin neu, geht es
    dort weiter.
  - Die Startseite besteht nur noch aus Filmen und Serien, ohne Sender.
  - Ohne Internet erscheint „Kein Internet“ mit einem Knopf, der direkt die WLAN-Einstellungen des Sticks öffnet. Ist die
    Verbindung da, macht die App von selbst weiter.
  - Flüssiger bei großen Angeboten: Startseite, Filme, Serien und Suche werden in kleinen Stücken berechnet, Tasten reagieren
    auch währenddessen. Neue Listen und Genres tauschen die Seite aus, ohne dass sie kurz verschwindet.
  - Laufende Sender werden nicht mehr nebenbei auf den Speicher des Sticks geschrieben (vorher mehrere GB pro Stunde).
  - Dazu viele behobene Fehler bei Auswahl, Tasten, Player, Fortschritt und Rückkehr aus dem Hintergrund.
- **Neu in 5.7: Genres statt Anbieter-Kategorien.**
  - „Filme“ und „Serien“ zeigen je Sprache einen gemeinsamen Bestand, geordnet nach Genre wie bei Netflix, das Beliebteste zuerst.
    Kategorien wie „Yerli Film 2024“ gibt es nicht mehr. Dazu „Neue Filme“/„Neue Serien“ und am Ende „Alle Filme“/„Alle Serien“.
  - Genre und Beliebtheit kommen von TMDB (Schlüssel nötig): beim ersten Mal im Hintergrund geladen, alle drei Tage erneuert.
    Was TMDB nicht kennt, ordnen Genre-Angabe und Kategoriename des Anbieters ein, der Rest steht unter „Alle Filme“.
  - Auf „Türkisch“ stehen türkische Produktionen vor synchronisierten. Die Startseite mischt beide Sprachen.
  - „Weil du … gesehen hast“ entfällt, „Empfohlen für dich“ bleibt. Pornografische Inhalte
    des Anbieters blendet die App überall aus (Filme, Serien, Sender, Suche).
- **Neu in 5.6: Sprachschalter, eigene Seite für den Verein, breite Hintergrundbilder.**
  - **Spiele des Vereins:** eigenes Symbol in der Leiste (Galatasaray: verschlungenes GS in Rot und Gelb, andere Vereine: Fußball).
    Die Seite zeigt das nächste Spiel mit Anstoßzeit, die Sender dazu und die drei Spiele danach. Auf der Startseite steht
    dafür keine Zeile mehr; Erinnerung vor dem Anpfiff und Ersatzsender laufen weiter. Ohne Verein gibt es kein Symbol.
  - **Deutsch | Türkisch:** „Filme“ und „Serien“ haben oben einen Schalter und zeigen nur Titel der gewählten Sprache (Titelbild,
    Top 10, Empfehlungen, Neuheiten und alle Kategorien). Die Wahl wird gemerkt. Er erscheint, wenn in den Einstellungen mehrere
    Sprachen gewählt sind. Titel ohne erkennbare Sprache stehen auf beiden Seiten.
  - **Getrennte Kategorien:** Die Sprache steht vor dem Namen („Türkisch · Komödien“). Enthält eine Kategorie des Anbieters
    mehrere Sprachen, wird sie aufgeteilt. Das gilt auch auf der Startseite und bei der Suche nach einem Genre.
  - **Bilder:** Info-Bereich, Startbild und Details zeigen das breite Bild des Anbieters,
    sonst das von TMDB (TMDB-Schlüssel). Das kleine Titelbild erscheint nicht mehr vorab; nur wenn es nirgends ein breites Bild
    gibt, füllt es vergrößert die ganze Fläche. Das Bild des nächsten Titels einer Reihe wird vorgeladen.
- **Neu in 5.5: neuer Player, eigene Suchseite, deutsche Texte, Sprachsuche.**
  - **Player:** Titel und Folge oben links, unten „Besetzung“, schmale Zeitleiste mit Zeiten und kleine Knöpfe (von vorn,
    Untertitel, Ton). Bei Serien schauen darunter die Folgen der Staffel hervor: Runter fährt die Reihe hoch, OK startet die
    Folge. Filme haben keine Folgenreihe, Live-TV auch keine Zeitleiste. „Besetzung“ braucht den TMDB-Schlüssel.
  - **Suche:** links eine Tastatur in deutscher Anordnung, rechts sofort die Treffer. OK auf dem Suchtext öffnet die Tastatur von Android.
  - **Deutsche Texte:** Liefert der Anbieter Beschreibung, Folgentitel oder Genre auf Englisch, zeigt die App den deutschen
    Text von TMDB (TMDB-Schlüssel). Deutsche und türkische Texte bleiben, wie sie sind.
  - **Sprachsuche:** hört direkt in der App zu (beim ersten Mal fragt Android nach dem Mikrofon). Geht das nicht, öffnet sich
    das Sprachfenster von Google, sonst nennt eine Meldung den Grund.
  - **Startanimation:** wird von Android gezeichnet und stockt nicht mehr, während die App ihre Listen lädt.
- **Neu in 5.4: Suche nach Genre und Thema, Besetzung, Filmreihen, Ton und Untertitel je Serie.**
  - **Suche versteht Beschreibungen:** „Türkische Komödien“, „Kriegsfilm“ oder „ich möchte einen Film gucken, wo es um Autos
    geht“, getippt oder gesprochen. Die Titelsuche bleibt, wie sie ist; passt ein Wort zu beidem („Krieg“), stehen die Titel
    zuerst und das Thema gibt es als Knopf. Serien erkennt die App am Genre des Anbieters, Filme mit TMDB-Schlüssel (Genre,
    Schlagwörter, Ursprungssprache), sonst nur über den Namen der Kategorie.
  - **Besetzung und Regie** stehen mit Foto in den Details; OK zeigt alle Titel dieser Person beim eigenen Anbieter (TMDB-Schlüssel).
  - **Filmreihen:** alle Teile, die der Anbieter hat, in richtiger Reihenfolge; im Abspann der Knopf „Nächster Teil“ (TMDB-Schlüssel).
  - **Tonspur und Untertitel** gelten für die ganze Serie statt nur für eine Folge. Bei Filmen gilt die Wahl nur für den Film.
  - **Untertitel-Aussehen:** Farbe und Hintergrund mit Vorschau in den Einstellungen.
  - In der Seitenleiste steht „IPFLIX“ immer ausgeschrieben.
- **Neu in 5.3: Update aus der App heraus.** IPFLIX schaut beim Start (höchstens alle 6 Stunden), ob es eine neue Version
  gibt, und zeigt „Update verfügbar“, aber nie während der Wiedergabe. OK lädt und prüft die Datei (Prüfsumme, Paket,
  Signaturschlüssel) und öffnet den Android-Installer; Anmeldung, Verlauf und Meine Liste bleiben. „Später“ blendet den
  Hinweis für einen Tag aus. Von Hand: Einstellungen → „Version und Update“ oder im Konto-Menü. Beim ersten Mal muss
  man IPFLIX einmalig das Installieren erlauben („Unbekannte Apps“). Ab Android 7.
- **Neu in 5.2: Seitenleiste und Bedienung.**
  - Das Menü liegt als schmale Symbolleiste links (Start, Live TV, Filme, Serien, Suche, Sprache, Konto). Im Fokus klappt sie auf und zeigt die Namen. Rechts geht es zurück in den Inhalt.
  - Die Tasten wurden überarbeitet: Menü-Taste öffnet das Konto- bzw. Zahnradmenü, Zurück und Escape gehen auf Unterseiten eine Ebene zurück, Medientasten (Pause, Spulen) funktionieren auch bei geöffneten Panels.
  - Die Suche: Hoch aus den Treffern führt zurück zur Suche in der Seitenleiste; eine einzelne Buchstabe-Suche zeigt die letzten Suchbegriffe.
  - Der Player merkt sich den Sender, auch nach dem Schließen („Vorheriger Sender“); ohne Dauer wird der Fortschritt trotzdem gespeichert; EPG-Einträge ohne Startzeit werden ausgeblendet.
  - **Konto wechseln:** Weiterschauen, Meine Liste, Bewertungen und Einstellungen bleiben beim Anmelden an einem anderen Konto erhalten.
- **Neu in 5.0: Einrichten mit dem Handy.** Die Anmeldeseite zeigt einen QR-Code. Mit der Handy-Kamera scannen
  (Handy im selben WLAN), auf der Seite die ganze Nachricht des Anbieters (Username, Password, Portal URL) oder den
  M3U-Link einfügen und senden: IPFLIX füllt alles aus und meldet sich selbst an. Die Seite läuft nur, solange die
  Anmeldung offen ist (höchstens 20 Minuten), nur im eigenen Netz und nur mit dem zufälligen Code aus dem QR-Code.
  Die ganze Nachricht kann man auch direkt ins erste Feld einfügen. Bei Updates bleibt die Anmeldung ohnehin erhalten.
- **Neu in 4.9:**
  - **Staffeln als Knöpfe** in den Seriendetails: links/rechts wählt die Staffel, die Folgen wechseln gleich mit
    (keine Android-Auswahlliste mehr). Vollständig gesehene Staffeln haben einen Haken.
  - **Einstellungen:** „Konto wechseln“ direkt im Bereich „Konto“ (Zurück führt wieder in die Einstellungen).
    Lange Erklärungen sind auf eine Zeile eingeklappt und klappen auf, sobald die Auswahl in diesem Bereich steht.
    Knopfreihen (z. B. Sprachen) gehen mit links/rechts auch über den Zeilenumbruch.
  - **Anbieter liefert keine Inhalte** (kurz nach dem Anmelden, Überlastung): Erklärung mit „Erneut laden“, IPFLIX fragt
    im Hintergrund selbst weiter nach. „Listen neu laden“ löscht bei einer leeren Antwort nicht mehr die gespeicherten
    Listen. Auch bei einer Wartungsseite des Anbieters lädt die App von selbst, sobald er wieder antwortet.
- **Neu in 4.8 (Prüfung durch 10 Agenten):**
  - **Serien:** ✓-Knopf je Folge, „Staffel als gesehen markieren“, Hinweis „Neue Folge“ bei weitergeschauten Serien,
    Specials am Ende, doppelte Folgen entfernt. Filme: „Fortsetzen“ und „↺ Von vorn“, danach „Erneut ansehen“.
  - **Live-TV:** im Info-Bereich die laufende Sendung mit Fortschritt und „Danach“, Programmzeile aktualisiert sich selbst,
    Senderliste im Player auch bei sehr vielen Sendern flüssig.
  - **Suche:** findet auch ohne Sonderzeichen (ı, ş, ü, ß), Wortanfänge zuerst, kleine Tippfehler erlaubt, jede Fassung nur einmal.
  - **Startseite:** keine doppelten Titel über die Reihen hinweg, Kategorien nach Sehgewohnheit, Erwachsenen- und
    Mini-Kategorien nicht auf der Startseite.
  - **Lieblingsverein:** „Anpfiff in X Min.“, die nächsten zwei Spiele, Erinnerung 10 Minuten vor Anpfiff, verlegte Spiele
    ausgeblendet, Süper Kupa (ATV/A Spor), LIVE-Kennzeichen.
  - **Anmeldung/Einstellungen:** Bereich „Konto“ (Abo gültig bis, belegte Streams), Warnung 5 Tage vor Ablauf, verständliche
    Fehlermeldungen statt Endlos-Laden, Seite „Anbieter nicht erreichbar“ mit automatischem Neuversuch, Zurück speichert.
  - **Fernbedienung:** gehaltenes OK startet nichts mehr doppelt, nach Zurück bleibt die Auswahl auf demselben Titel,
    Fehlerhinweise lassen sich mit Zurück schließen, kurzes Anstoßen am Reihenende.
  - **YouTube-Trailer:** Werbung wird übersprungen, Zustimmungsseite automatisch abgelehnt und beim Zurückgehen übersprungen.
  - **Player und Leistung:** Pause bleibt nach Neuverbindung, im Hintergrund gibt der Film-Player Speicher frei,
    Hintergrund-Aktualisierung der Listen ohne Ruckeln.
- **Wie bei Netflix:**
  - **Top 10 der letzten Woche** (Filme und Serien, mit Rangnummern; beliebteste Titel laut TMDB, nur mit TMDB-Schlüssel).
  - **Bewerten** in den Details: 👎 / 👍 / ❤. Beeinflusst die Empfehlungen, abgelehnte Titel werden nicht mehr vorgeschlagen.
  - **Mehr wie dieser** in den Details (gleiche Genres, dann gleiche Kategorie).
  - **Überrasch mich** im Titelbild der Startseite: spielt einen passenden, noch nicht gesehenen Titel.
  - **Zuletzt gesucht** beim Öffnen der Suche.
  - **Tempo** 0,5× bis 1,5× im Zahnrad-Menü (Filme/Serien, gilt für den aktuellen Titel).
  - **Schaust du noch?** nach 3 Stunden ohne Tastendruck (Live gibt dabei die Verbindung frei).
  - **Untertitel-Größe** in den Einstellungen.
- **Bild:** bis 4K, Hardware-Decoder, Bildwiederholrate passend zur Sendung (50 Hz / 24 Hz, abschaltbar).

## Aufbau

- `app-ui/index.html`: die Oberfläche (läuft in der WebView der App), dazu `broadcast.json`, `icon.png`, `lib/`.
- `android/`: die Android-TV-App (Paket `com.ipflix.app`, Kotlin, media3/ExoPlayer). Der Bau kopiert `app-ui/` in die App.
- `index.html` (Wurzel): Download-Seite für GitHub Pages. Die frühere Web-Version und der Cloudflare-Worker
  sind abgeschaltet.

## Bauen

```
cd android
IPFLIX_KEY_PASS=<privates Passwort> ./build-release.sh
```

Der Signatur-Schlüssel liegt nur verschlüsselt im Repo (`android/app/ipflix-release.jks.enc`). Das Passwort
ist privat und steht nirgends im Repo; es ist als Umgebungsvariable `IPFLIX_KEY_PASS` in der Claude-Umgebung des
Inhabers hinterlegt. Ohne Passwort lässt sich keine Update-fähige APK bauen. Seit 4.2 neuer Schlüssel (einmalige
Neuinstallation nötig).

Veröffentlichen: APK als `tv.apk` und dazu `version.json` in die Wurzel von `main` legen, immer beide im selben Commit
(sonst passt die Prüfsumme nicht und die App lehnt das Update ab). Der Text im Hinweis steht in `android/release-notes.txt`:

```
android/make-version.sh tv.apk version.json
```

## Sicherheit und Daten

- Zugangsdaten, Verlauf und Einstellungen bleiben auf dem Gerät. Die App sendet nichts davon an Dritte und
  schließt sich von der Android-Cloud-Sicherung aus.
- Für die Update-Suche ruft die App `version.json` und `tv.apk` bei GitHub ab (`keremik.github.io`, ersatzweise
  `raw.githubusercontent.com`); dabei werden keine Zugangsdaten oder Verläufe übertragen.
- Mit TMDB-Schlüssel fragt die App bei `api.themoviedb.org` nach Titeln, Personen und Genres (Top 10, Poster, Besetzung,
  Filmreihen, Genre-Suche). Dabei gehen Filmtitel und Suchthemen an TMDB, keine Zugangsdaten und kein Verlauf.
- Die Sprachsuche braucht die Mikrofon-Erlaubnis. Zugehört wird nur, solange „Sprich jetzt“ zu sehen ist; die Erkennung
  übernimmt der Sprachdienst des Geräts (meist Google), die App speichert keine Aufnahmen.
- Alle Anzeigetexte des Anbieters werden als Text gesetzt, nie als HTML ausgeführt; die Oberfläche hat eine
  Content-Security-Policy.
