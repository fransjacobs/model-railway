# JCS gebruiken

Deze beknopte handleiding beschrijft de stappen om een baan in JCS in te stellen, van het kiezen van een centrale tot het laten rijden van treinen.

## Inhoudsopgave

- [Voordat je begint](#voordat-je-begint)
- [1. Kies en verbind een centrale](#1-kies-en-verbind-een-centrale)
- [2. Voeg locomotieven toe](#2-voeg-locomotieven-toe)
- [3. Voeg accessoires toe](#3-voeg-accessoires-toe)
- [4. Teken de layout](#4-teken-de-layout)
- [5. Koppel tegels aan fysieke accessoires en sensoren](#5-koppel-tegels-aan-fysieke-accessoires-en-sensoren)
- [6. Configureer blokken](#6-configureer-blokken)
- [7. Genereer en controleer rijwegen](#7-genereer-en-controleer-rijwegen)
- [8. Configureer stations (optioneel)](#8-configureer-stations-optioneel)
- [9. Maak een back-up van je instellingen](#9-maak-een-back-up-van-je-instellingen)
- [10. Test handmatige bediening](#10-test-handmatige-bediening)
- [11. Start automatisch rijden](#11-start-automatisch-rijden)

## Voordat je begint

Zorg dat de modelbaan, centrale en terugmeldhardware beschikbaar zijn. JCS ondersteunt onder meer Märklin CS2/CS3, ESU ECoS en Uhlenbrock Intellibox2. De verbindingsinstellingen zijn afhankelijk van de gebruikte hardware. Zie de [interfacehandleiding](INTERFACES.md) voor details.

Denk eerst na over de indeling van de baan:

- Voor het genereren van rijwegen zijn minimaal twee blokken nodig.
- **Elk blok vereist twee terugmeldsensoren**, één aan elk uiteinde. JCS noemt deze de **Enter-** en **In-sensor**. Enter detecteert dat een trein het blok binnenrijdt; In bevestigt dat de trein het andere uiteinde heeft bereikt en volledig in het blok staat. Welke fysieke sensor welke rol heeft, hangt af van de rijrichting.
- Plaats wissels buiten blokken. Een blok is een spoorsectie waar één trein kan staan zonder andere rijwegen te hinderen.
- Noteer de adressen van locomotieven, wissels, seinen en terugmeldsensoren.

## 1. Kies en verbind een centrale

Open de configuratie van de centrale en kies het type centrale dat de baan aanstuurt.

Vul de verbindingsgegevens in (bijvoorbeeld netwerkadres en poort of de seriële poort), stel waar nodig de juiste centrale als standaard in en maak verbinding.

Als de terugmelding via een aparte interface loopt, zoals een HSI-S88, configureer die interface dan ook.

Voorbeeld Intellibox2:

![Centrale Intellibox2](assets/commandStationIntellibox.png)

Voorbeeld Märklin CS3:

![Centrale Märklin CS3](assets/commandStationCs3Connected.png)

Klik op **Activeer** om de gekozen centrale in JCS te activeren. Klik daarna op **Update Feedback Sensors** om de terugmeldsensoren in JCS aan te maken.

Controleer voordat je verdergaat of JCS aangeeft dat de centrale verbonden is.

![Centrale verbonden](assets/commandStationConnected.png)

Na activering maakt JCS verbinding met de gekozen centrale. Valt de verbinding weg, dan probeert JCS deze automatisch te herstellen.

![Centrale niet verbonden](assets/commandStationReConnecting.png)

## 2. Voeg locomotieven toe

Open de locomotiefinstellingen. Importeer locomotieven vanaf de centrale als die dat ondersteunt, of maak ze handmatig aan. Controleer het adres, de naam, de decoder- en centrale-toewijzing en de beschikbare functies of afbeelding. Vul ook eventuele eigenschappen in voor treinlengte of pendelbedrijf.

Locomotieven handmatig invoeren:

![Handmatig locomotieven invoeren](assets/locoSettingsManual.png)

Locomotieven importeren vanaf de centrale: bij de ESU ECoS en Märklin CS2/CS3 kunnen locomotieven automatisch worden geïmporteerd.

![Locomotieven importeren](assets/locoSettingsSynch.png)

Voor automatisch rijden moet de locomotiefregistratie overeenkomen met de locomotief die fysiek op de baan staat. Controleer het adres voordat je gaat rijden!

## 3. Voeg accessoires toe

Open de accessoire-instellingen. Importeer accessoires als de centrale dit ondersteunt, of maak ze handmatig aan. Voeg ten minste de wissels en seinen toe die in de layout voorkomen. Controleer het adres en protocol en, voor seinen, het type. Stel waar van toepassing ook de schakeltijd van wissels in.

Accessoires handmatig instellen, inclusief het adres van een wissel of sein:

![Accessoires handmatig invoeren](assets/accessoriesManual.png)

Accessoires importeren vanaf de centrale: bij de ESU ECoS en Märklin CS2/CS3 kunnen accessoires automatisch worden geïmporteerd.

![Accessoires importeren](assets/accessoriesSynch.png)

## 4. Teken de layout

Open de layout-editor en teken het schematische baanplan met spoortegels, blokken, wissels, sensoren en seinen. Laat de tekening overeenkomen met de fysieke baan: aangrenzende tegels moeten de juiste verbindingen tonen en blokken moeten bruikbare treinsecties voorstellen. Gebruik de bewerkmodus (Ctrl+E) wanneer dat nodig is.

Plaats voor elk blok de twee sensortegels bij de fysieke uiteinden die ze voorstellen. Voeg tegels toe voor accessoires zoals wissels en seinen, zodat je ze in de volgende stap kunt koppelen. Maak regelmatig een back-up via **File → Backup**.

![Layout tekenen](assets/jcsEditLayout.png)

## 5. Koppel tegels aan fysieke accessoires en sensoren

Een tegel is de grafische weergave van een onderdeel; de fysieke apparatuur is daarmee nog niet gekoppeld. Klik met de rechtermuisknop op de tegel, open de eigenschappen en selecteer het bijbehorende accessoire of de bijbehorende sensor. Herhaal dit voor iedere wissel-, sein- en sensortegel.

![Wisseleigenschappen](assets/turnoutProperties.png) ![Seineigenschappen](assets/signalProperties.png) 

De Sensor Monitor maakt het koppelen van sensoren eenvoudiger. Je kunt daar zien welk sensoradres of welke sensornaam actief wordt. Activeer één sensor op de baan en kijk welke registratie in JCS verandert.

![Sensor Monitor](assets/sensorMonitor.png)

Koppel die registratie vervolgens aan de juiste tegel. Herhaal dit één sensor tegelijk om verwisseling van adressen te voorkomen. Test accessoires vanuit JCS en controleer of de fysieke wissel of het sein reageert.

![Sensoreigenschappen](assets/sensorProperties.png)

## 6. Configureer blokken

Open de eigenschappen van ieder blok. Wijs de **twee vereiste sensoren** aan het blok toe en stel hun Enter-/In-rol en de richtingskoppeling in. Beide sensoren zijn vereist voor automatisch rijden; één sensor per blok is onvoldoende. Je kunt de sensoren automatisch koppelen met de knop **Link**.

Wijs zo nodig ook de seinen toe die het blok beveiligen of regelen. Stel blokkenmerken in, zoals de naam en lengte. Vul realistische trein- en bloklengtes in als je lengtecontrole gebruikt. JCS slaat de controle over als een van beide waarden nul is.

![Blokeigenschappen](assets/blockProperties.png)

Klik in het hoofdscherm op **Home** om het bedienscherm te openen. Klik met de rechtermuisknop op een blok om eigenschappen zoals wachttijden en permissies in te stellen. Je kunt dit scherm ook gebruiken om een locomotief aan een blok toe te wijzen voordat je automatisch gaat rijden.

![Bloktoewijzingen](assets/blockAssignments.png)  ![Blokwachttijden](assets/blockWaitTimes.png)  ![Blokpermissies](assets/blockPermissions.png)

## 7. Genereer en controleer rijwegen

Klik in de bewerkmodus op de knop **Route**. Het routevenster verschijnt aan de rechterkant van het scherm.

![Routeknop](assets/routeButton.png) 

Klik in het routevenster op **Trace** om vanuit de layout rijwegen te genereren. Klik op een route in het venster om het pad op de layout te tonen. Het vertrekblok wordt groen en het aankomstblok paars weergegeven.

![Toon Route](assets/layoutEditSelectRoute.png)

Controleer en configureer de gegenereerde rijwegen in het rijwegvenster (**Menu → Settings → Driveways**). Daar zie je welke wissels JCS zal omzetten. Je kunt er ook permissies en, waar van toepassing, de te tonen seinbeelden instellen. 

![Rijweg details](assets/drivewayDetails.png)

![Rijweg wissels](assets/drivewayCommands.png)

![Rijweg sein](assets/drivewaySignal.png)

## 8. Configureer stations (optioneel)

Als je stationsbedrijf gebruikt, groepeer dan de betreffende blokken in een station en stel het vertrekbeleid in, bijvoorbeeld het minimumaantal locomotieven en de vertrekvolgorde, voor zover die instellingen beschikbaar zijn.

![Station](assets/stationStation.png) 

Controleer of de juiste blokken in het station zitten en of de regels overeenkomen met de gewenste wachttijd en vertrekvolgorde.

![Station blokken](assets/stationMembers.png)

## 9. Maak een back-up van je instellingen

JCS bewaart de configuratie in een database. Gebruik **File → Backup** om vóór belangrijke wijzigingen of een upgrade een back-up te maken.

![Backup](assets/jcsBackup.png)

Met **File → Restore** herstel je een databaseback-up. Daarna start JCS opnieuw op.

![Restore](assets/jcsRestore.png)

![JCS afsluiten na het herstellen van een back-up](assets/jcsQuitAfterRestore.png)

## 10. Test handmatige bediening

Controleer de hardware handmatig voordat je automatisch gaat rijden. Open de bestuurderscabine door in het locomotievenoverzicht op een locomotief te dubbelklikken. Test of de locomotief op lage snelheid rijdt en of de functies werken.

![Bestuurderscabine](assets/jcsDriverCab.png)

Klik op een wissel of sein in de layout om de accessoirebediening te testen. Controleer ook of de Sensor Monitor op elke terugmeldsensor reageert en of de blokbezetting op het scherm overeenkomt met de positie van de fysieke trein.

![Blok met toegewezen locomotief](assets/blockPropertiesWithLocAssigned.png)

## 11. Start automatisch rijden

Plaats iedere locomotief fysiek in een bekend blok en wijs die locomotief in JCS aan dat blok toe. Controleer de getoonde rijrichting en corrigeer zo nodig via de blokbediening de aankomstzijde of rijrichting. Controleer of beide sensoren en de blokstatus overeenkomen met de positie van de trein.

Schakel **AutoPilot** in om automatisch rijden te activeren. JCS wijst locomotieven op de baan een dispatcher toe. Start een locomotief via het blokmenu, of gebruik **Start All Locomotives** wanneer de baan gereed is. Volg de dispatcher-lijst en layout: gereserveerde rijwegen en blokstatussen laten zien wat JCS doet.

![Autopilot ingeschakeld](assets/autopilotOn.png)

Begin met een klein aantal locomotieven en observeer een volledige verplaatsing van blok naar blok. Start één locomotief door met de rechtermuisknop op het blok met die locomotief te klikken en vervolgens **Start Locomotive** te kiezen. Alleen die locomotief gaat dan rijden.

Stop het automatisch rijden als de gekozen rijweg, sensorreactie of bezetting niet klopt. Corrigeer eerst de layout, sensorkoppeling, rijweg of locomotieftoewijzing.

![Alle locomotieven rijden automatisch](assets/allLocosRunning.png)
