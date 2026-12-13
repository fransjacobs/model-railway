# JCS - Java Central Station

🌐 **[Read this README in English](README.md)**

🎯 *Een open-sourceproject voor modelspoorautomatisering.*

[![Licentie](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](#licentie)  
[![Nieuwste stabiele release](https://img.shields.io/github/v/release/fransjacobs/model-railway)](https://github.com/fransjacobs/model-railway/releases/latest)  
[![GitHub-issues](https://img.shields.io/github/issues-raw/fransjacobs/model-railway)](https://github.com/fransjacobs/model-railway/issues) <br>
[![Model Railroad Automation](https://img.shields.io/badge/Model_Railroad-Automation-blue)]()  
[![Java CI met Maven](https://github.com/fransjacobs/model-railway/actions/workflows/maven.yml/badge.svg?branch=master)](https://github.com/fransjacobs/model-railway/actions/workflows/maven.yml)  
[![Laatste GitHub-commit](https://img.shields.io/github/last-commit/fransjacobs/model-railway)]()
[![Release bouwen en publiceren](https://github.com/fransjacobs/model-railway/actions/workflows/release.yml/badge.svg)](https://github.com/fransjacobs/model-railway/actions/workflows/release.yml)

## 🚂 Over JCS

JCS (Java Central Station) is een *open-sourceproject* dat modelspoorbanen met software tot leven brengt.

Ik ben dit project uit nieuwsgierigheid begonnen: om te leren, plezier te hebben en te ontdekken hoe ver ik modelspoorautomatisering kon brengen zonder afhankelijk te zijn van gesloten commerciële systemen.

Inmiddels is het uitgegroeid tot een volledige applicatie waarmee je:

- Een baanplan kunt tekenen en treinen handmatig of automatisch kunt besturen.
- JCS kunt verbinden met ondersteunde hardware, waaronder Märklin CS2/CS3, ESU ECoS, Uhlenbrock Intellibox2, DCC-EX en HSI-S88.
- Treinen automatisch kunt laten rijden met Autopilot of handmatig kunt besturen vanuit de Driver Cab.
- Live terugkoppeling van sensoren en wissels op je baan kunt bekijken.
- Zonder hardware kunt experimenteren met het Virtual Command Station.
- Schermen op afstand kunt bekijken van centrales die VNC ondersteunen.

Het doel is een *open*, uitbreidbaar en gebruiksvriendelijk project te bieden aan iedereen die graag met treinen en code experimenteert. 🚉✨

## 📄 Gebruikershandleiding

Deze beknopte [gebruikershandleiding](gebruik.md) beschrijft hoe je een baan instelt en treinen met JCS bestuurt.

De [wiki](https://github.com/fransjacobs/model-railway/wiki) is nog in ontwikkeling.

## 🎯 Waarom dit project?

Veel commerciële oplossingen voor modelspoorautomatisering voelen als een **black box**: ze kunnen gesloten en star zijn, en soms meer bieden dan ik voor mijn hobbybaan nodig heb.

Ik begon **JCS** omdat ik:

- **Wilde leren door te bouwen**.
- **Vrij wilde experimenteren** met nieuwe ideeën.
- Bovenal **plezier wilde hebben met het rijden van treinen**! 🚂✨

Door JCS *open source* te maken, hoop ik ook andere hobbyisten te **inspireren**:

- Knutselaars die onder de motorkap willen kijken.
- Bouwers die zelf functies willen toevoegen.
- Iedereen die een gratis en flexibele oplossing voor een modelspoorbaan zoekt.

## ✨ Belangrijkste functies

- **Ondersteuning voor centrales en interfaces**: verbinding met Märklin CS2/CS3, ESU ECoS, Uhlenbrock Intellibox2 (LocoNet), DCC-EX en HSI-S88.
- **Layout-editor**: ontwerp sporen, blokken en sensoren met de grafische editor.
- **Automatisch rijden**: laat Autopilot de rijwegen en het blokbeheer regelen.
- **Handmatige bediening**: bestuur treinen met de ingebouwde Throttle/Driver Cab.
- **Live overzicht**: bekijk de terugkoppeling van sensoren, wissels, seinen en blokken.
- **Virtueel Command Station**: experimenteer op het scherm zonder hardware aan te sluiten.
- **Toegang op afstand**: gebruik de ingebouwde VNC-viewer met Märklin CS3- en ESU ECoS-systemen.

> Of je nu voor Autopilot kiest of zelf rijdt, met JCS komt je modelspoorbaan tot leven!

## 🖼️ Schermafbeeldingen

### Hoofdscherm
![Hoofdscherm](assets/mainscreen.png)

### Editor voor het baanplan
![Hoofdscherm in bewerkmodus](assets/mainscreen-edit-layout.png)

### Terugmeldsensor monitor
![Terugmeldsensormonitor](assets/sensor_monitor.png)

### Bestuurderscabine voor een locomotief
![Bestuurderscabine](assets/drivercab-dialog.png)

### Hoofdscherm met een VNC-verbinding met een Märklin CS3
![Hoofdscherm met VNC-verbinding](assets/mainScreen-VNC.png)

### Centrale-instellingen voor Märklin CS3
![Centrale-instellingen](assets/command-station-CS3.png) 

## ⚙️ Ondersteunde centrales en interfaces

JCS ondersteunt verschillende centrales en terugmeldinterfaces voor commerciële en zelfgebouwde modelspooropstellingen:

- **[Märklin CS3](https://www.marklin.nl/producten/details/article/60216)**

- **[Märklin CS2](https://www.marklin.nl/producten/details/article/60215)** — [Protocoldocumentatie](http://streaming.maerklin.de/public-media/cs2/cs2CAN-Protokoll-2_0.pdf)

- **[ESU ECoS](https://www.esu.eu/)** — [ESU-protocoldocumentatie](https://github.com/cbries/railessentials/blob/master/ecoslibNet48/Documentation/ecos_pc_interface3.pdf) — [Community-protocolspecificatie](https://github.com/TabalugaDrache/TCPEcos/files/13458970/Netzwerkspezifikation_2023.pdf)

- **[Uhlenbrock Intellibox2](https://www.uhlenbrock.de/de_DE/produkte/prodarch/I1F5AE2E-001.htm!ArcEntryInfo=0004.61.I1F5AE2E)** — [LocoNet Personal Edition-documentatie](https://www.digitrax.com/support/loconet/loconetpersonaledition.pdf)

- **[DCC-EX](https://dcc-ex.com)**

- **[HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb)** — of gebruik de [zelfbouwversie](https://mobatron.4lima.de/2020/05/s88-scanner-mit-arduino)

## 🔧 Huidige status en roadmap

JCS is volop in ontwikkeling. Volg de voortgang, meld problemen of stel functies voor via de [GitHub-issuespagina](https://github.com/fransjacobs/model-railway/issues).

De huidige aandachtspunten zijn:

- De gebruikservaring en documentatie verbeteren.
- Het rijgedrag en de grafische gebruikersinterface verbeteren.
- Ondersteuning voor meer hardware toevoegen.
- De internationalisatie (meertalige ondersteuning) verbeteren.
- De dekking van unit tests uitbreiden.

## 🎮 Wil je JCS zelf proberen?

Je bent van harte welkom om JCS uit te proberen!

Controleer vooraf of je baan aan een paar voorwaarden voldoet:

- Elk blok moet **twee terugmeldsensoren** hebben: een Enter-sensor en een In-sensor.
- Een **wissel** mag geen onderdeel zijn van een blok.
- Je baan moet **minimaal twee blokken** bevatten.

Is je baan klaar? Lees dan de [gebruikershandleiding](gebruik.md) om deze in te stellen en Autopilot of handmatige bediening met de Driver Cab uit te proberen.

### 💾 Download een kant-en-klare release

Download de [nieuwste stabiele release](https://github.com/fransjacobs/model-railway/releases/latest). De badge hierboven toont het versienummer. Releasekandidaten en oudere versies vind je in het [volledige releaseoverzicht](https://github.com/fransjacobs/model-railway/releases).

- De releasepagina van elke versie bevat de release notes en downloads.
- JCS wordt geleverd met de benodigde afhankelijkheden en een Java Runtime Environment (JRE).

### 🏗 Bouw JCS vanuit de broncode

Wil je JCS zelf bouwen?

- Bekijk [BUILDING_NL.md](BUILDING_NL.md) voor **volledige bouwinstructies**, inclusief benodigde libraries, Maven-commando's en tips voor probleemoplossing.
- Zelf bouwen is aanbevolen als je de nieuwste ontwikkelversie van JCS wilt proberen.

### ⚙️ Instellen en gebruiken

Ga aan de slag met JCS via deze documentatie:

- **Installatie en configuratie**: [JCS_SETUP_NL.md](JCS_SETUP_NL.md) — stapsgewijze instructies om je baan in te stellen en JCS te starten.
- **Rijden en automatisering**: [DRIVING_NL.md](DRIVING_NL.md) — lees hoe je treinen handmatig of met Autopilot bestuurt.
- **Interfacedocumentatie (Engelstalig)**: [INTERFACES.md](INTERFACES.md) — technische informatie over het aansluiten van centrales, sensoren en blokken. Er is nog geen Nederlandse versie.

> Tip: begin met een kleine baan en een paar treinen. Zo kun je de functies verkennen voordat je opschaalt naar een grotere baan.

## 🤝 Bijdragen

Bijdragen zijn **altijd welkom**! Je kunt helpen door:

- Problemen te melden via de [GitHub-issuespagina](https://github.com/fransjacobs/model-railway/issues).
- Nieuwe functies of verbeteringen voor te stellen.
- Pull requests met oplossingen of uitbreidingen in te dienen.
- Contact op te nemen met vragen of feedback.
- De ontwikkeling te steunen via de koffielink hieronder.

Jouw bijdrage helpt JCS voor iedereen beter te maken.

## 📄 Licentie

Dit project is gelicentieerd onder de **Apache License 2.0**. Zie het bestand [LICENSE](LICENSE) voor de volledige licentievoorwaarden.

## 🙌 Bijdragers

Veel dank aan iedereen die dit project steunt!

<table>
<tr>
    <td align="center">
        <a href="https://www.buymeacoffee.com/fransjacobs" target="_blank">
            <img src="https://cdn.buymeacoffee.com/buttons/default-orange.png" alt="Trakteer me op een koffie" height="41" width="174"/>
        </a>
        <br />
        <sub>Steun de ontwikkeling en houd de treinen rijdend!</sub>
    </td>
</tr>
</table>

Ik hoop dat dit project je inspireert om **te experimenteren, te knutselen en plezier te hebben met modeltreinen en code!**

## 📜 Auteursrecht 2018–2026 Frans Jacobs

Hierbij wordt kosteloos toestemming verleend aan iedereen die een kopie verkrijgt van deze software en de bijbehorende documentatiebestanden (de "Software") om de Software **zonder beperking** te gebruiken, kopiëren, wijzigen, samenvoegen, publiceren, distribueren, in sublicentie te geven en/of te verkopen, en om personen aan wie de Software wordt verstrekt dit eveneens toe te staan, onder de volgende voorwaarden:

De bovenstaande copyrightvermelding en deze toestemmingsverklaring moeten worden opgenomen in alle kopieën of substantiële delen van de Software.

**DE SOFTWARE WORDT GELEVERD "ZOALS DEZE IS", ZONDER ENIGE GARANTIE**, expliciet of impliciet. Dit omvat onder meer, maar is niet beperkt tot, garanties van verkoopbaarheid, geschiktheid voor een bepaald doel en niet-inbreuk. In geen geval zijn de auteurs of auteursrechthebbenden aansprakelijk voor claims, schade of andere aansprakelijkheid, op grond van een overeenkomst, onrechtmatige daad of anderszins, die voortvloeit uit of verband houdt met de Software of het gebruik daarvan.

> Bedankt dat je deel uitmaakt van de JCS-community. Elke bijdrage, suggestie of kop koffie helpt dit hobbyproject draaiende te houden! 🚂✨
