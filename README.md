# Vertragsmanager

Native Android-App für Android 11 oder neuer. Das Gerät benötigt einen hardwaregestützten Android Keystore für AES-256. Vertragsdaten, Stammdaten und Dokumente bleiben im privaten App-Speicher. Backups werden ausschließlich über die Android-Dateiauswahl erstellt und eingelesen.

## Bauen

Mit JDK 17 und Android SDK 35 im Projektverzeichnis ausführen.

```powershell
.\gradlew.bat :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease
```

Ein Erstbuild braucht Zugriff auf Google Maven und Maven Central. Die optimierte ARM64-APK liegt unter `app/build/outputs/apk/release/app-release.apk`. Für ein Update einer bestehenden Installation benötigt der Build denselben lokalen Signaturschlüssel wie die ursprüngliche APK. Vergleiche das Zertifikat mit dem vorherigen Release vor der Veröffentlichung.

Verträge, Dokumente und Backups funktionieren offline. Die standardmäßig aktive Update-Prüfung fragt beim App-Start über HTTPS den neuesten öffentlichen GitHub-Release ab. Vertragsdaten und Zugangsdaten werden dabei nicht übertragen. Unter **Einstellungen → App-Updates** lässt sich die Automatik ausschalten und eine manuelle Prüfung starten. Wenn ein Update verfügbar ist, öffnet die App auf Wunsch die GitHub-Release-Seite.

Die Geräteprüfung läuft mit `.\gradlew.bat :app:connectedDebugAndroidTest` auf einem Android-Gerät mit hardwaregestütztem Keystore. Der Test erzeugt einen Testvertrag, ein PDF und zwei getrennte Testdatenbanken im privaten App-Cache.

## Laufzeiten und Wiederherstellung

Das Ende der Mindestlaufzeit wird vom Vertragsbeginn berechnet. Ist die zugehörige Kündigungsfrist bereits verstrichen, sucht die App die nächste fristgerecht kündbare Verlängerungsperiode. Einmalzahlungen werden in der Vertragsansicht gezeigt und bei laufenden Fixkosten ausgelassen.

Beim Zusammenführen bleiben vorhandene Verträge und Anhänge erhalten. Neue Vertrags-IDs werden mit ihren Dokumenten übernommen. Lokale Stammdaten haben Vorrang, sofern sie bereits ausgefüllt sind. Beim Ersetzen werden sämtliche Daten erst nach vollständiger Prüfung des Backups ausgetauscht.

Dateivorschauen bleiben im Arbeitsspeicher. Die App-Sperre verwendet die Android-Geräteauthentifizierung, während der hardwaregestützte Schlüssel auch für geplante Erinnerungen nach einem Neustart verfügbar bleibt. Exakte Erinnerungen benötigen auf unterstützten Android-Versionen die entsprechende Systemfreigabe.

Die App unterstützt PDF, JPEG, PNG und WebP mit bis zu 24 MiB pro Dokument. Das Backup verarbeitet bis zu 1 GiB unkomprimierte Archivdaten einschließlich eines Datensatzes von bis zu 16 MiB.

## Aufbau

- `domain` enthält das Vertragsmodell sowie die Fristen- und Kostenrechnung.
- `data` enthält Room mit SQLCipher, Android Keystore, verschlüsselte Dokumente und Backup.
- `platform` enthält lokale Erinnerungen, PDF-Vorschau, Teilen und Drucken.
- `ui` enthält die Material-3-Ansichten. Der ViewModel verwaltet Ansichtsstatus und Schreibvorgänge.
