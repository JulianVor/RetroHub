# ChatGPT

Fragen am W995 stellen, beantwortet über den eigenen ChatGPT-Tarif. Ein API-Schlüssel ist nicht nötig. Grundlage ist die [Tarifnutzung über „Sign in with ChatGPT“](https://developers.openai.com/siwc/token-sharing-open-source), die OpenAI für Open-Source-Apps als Vorschau anbietet. Verfügbar nur auf dem selbst gehosteten Server.

## Einrichten

1. Im Dashboard „ChatGPT“ öffnen und „Mit ChatGPT fortfahren“ wählen.
2. „Bei OpenAI anmelden“ öffnet einen neuen Tab. Dort anmelden und die Nutzung des Tarifs erlauben.
3. Der Browser landet auf einer Adresse, die mit `http://127.0.0.1:1455` beginnt, und meldet, dass sie nicht erreichbar ist. Das ist richtig: OpenAI erlaubt für diesen Weg nur eine Rückkehr zum eigenen PC.
4. Die vollständige Adresse kopieren, im Dashboard einfügen und „Verbinden“ wählen. Sie gilt einmal und nur für diese Anmeldung.
5. Modell wählen und eine Testfrage stellen.

Am gekoppelten W995 steht danach „ChatGPT“ im Menü. Jeder mit entsperrtem Handy kann dort fragen und den laufenden Chat lesen.

## Bedienung am W995

OK öffnet das Eingabefeld, bis 400 Zeichen. Die Antwort wächst auf dem Bildschirm. Hoch und runter scrollen, links und rechts blättern durch längere Antworten und frühere Fragen. Taste 0 lädt neu. In den Optionen beginnt „Neuer Chat“ von vorn. Für aktuelle Themen sucht ChatGPT im Internet, sofern OpenAI das für Modell und Konto erlaubt. Bilder gibt es nicht.

## Kontingent und Daten

Fragen zählen zum selben Kontingent wie andere Apps, die den Tarif nutzen. In den [ChatGPT-Einstellungen](https://chatgpt.com/settings/usage) lässt sich RetroHub begrenzen und festlegen, ob es nach dem Limit Guthaben verwenden darf.

An OpenAI gehen die Frage, bis zu neun vorherige Fragen und Antworten aus demselben Chat, eine kurze Anweisung zum Format sowie Datum und Uhrzeit. Der Chat liegt nur im Arbeitsspeicher des Servers und verschwindet nach sechs Stunden ohne Nutzung, beim Neustart oder mit „Neuer Chat“. Die Anmeldung liegt mit `RH_KEY` verschlüsselt in der Datenbank. Sie endet nach 30 Tagen, wenn weder ChatGPT noch der Startabruf der App sie erneuert.

„Abmelden“ beendet die Sitzung bei OpenAI und löscht die Zugangsdaten.
