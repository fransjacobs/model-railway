# JCS-architectuur

## Doel en reikwijdte

JCS (Java Central Station) is een desktopapplicatie voor het monitoren en besturen van een modelspoorbaan. De applicatie ondersteunt handmatige besturing van locomotieven en accessoires, weergave van het baanplan, sensorfeedback en automatisch rijden met Autopilot.

Dit document beschrijft de architectuur van de aangeleverde broncode. Het vervangt het eerdere eisenconcept, dat vooral de gewenste werking beschreef en niet de huidige implementatie.

## Architectuuroverzicht

JCS bestaat uit een Swing-gebruikersinterface, een command station-facade, hardwaregerichte controlleradapters, een persistent domeinmodel en de Autopilot-runtime.

```mermaid
flowchart TD
  App["JCS opstart"] --> UI["Swing-gebruikersinterface"]
  UI --> Facade["JCSCommandStation-facade"]
  Auto["Autopilot RailController"] --> Facade
  Facade --> Roles["Decoder-, accessoire- en feedbackcontrollers"]
  Roles --> Adapters["Hardwaregerichte adapters"]
  Adapters --> Stations["Fysieke of virtuele centrales"]
  Adapters --> Events["Sensor-, locomotief-, accessoire-, stroom- en verbindingsevents"]
  Events --> Facade
  Facade --> UI
  Events --> Monitor["Autopilot SensorMonitor"]
  Monitor --> Auto
  UI --> Store["PersistenceService / H2-database"]
  Auto --> Store
```

## Applicatie en gebruikersinterface

`jcs.JCS` initialiseert de applicatie, de persistentieservice, de command station-facade en het hoofdvenster. De desktopinterface is gebouwd met Swing. `JCSFrame` coördineert de hoofdschermen en menu's; layoutpanelen en tegels tonen en bewerken het schematische baanplan. Dialoogvensters en instellingenpanelen beheren centrales, locomotieven, accessoires, blokken, stations, routes en weergavevoorkeuren.

De interface verstuurt besturingsverzoeken via `JCSCommandStation` en luistert naar events die het baanplan, de sensormonitor, locomotiefweergaven en statusvensters bijwerken. De interface communiceert niet rechtstreeks met elke hardwareprotocolimplementatie.

## Grens met de command stations

`JCSCommandStation` is de applicatiefacade tussen de interface, Autopilot en de command station-controllers. Deze biedt een gedeelde API voor decoderbesturing van locomotieven, accessoirebesturing en feedback. De bijbehorende controllerinterfaces zijn `DecoderController`, `AccessoryController` en `FeedbackController`.

`ControllerFactory` maakt controllerimplementaties aan op basis van de opgeslagen configuratie van het command station. Een adapter kan een of meer controllerrollen implementeren. DCC-EX bestuurt bijvoorbeeld locomotieven en accessoires, terwijl HSI-S88 als afzonderlijke interface de terugmeldsensoren levert. Capability-instellingen in de configuratie geven aan welke functies een adapter ondersteunt.

De meegeleverde standaarddatabaseconfiguratie bevat:

- Märklin Central Station 2/3 via het netwerk.
- ESU ECoS via het netwerk.
- Uhlenbrock Intellibox 2 via LocoNet over een seriële verbinding.
- DCC-EX via het netwerk of een seriële verbinding.
- HSI-S88 via een seriële verbinding voor feedback.
- Een virtueel command station voor softwarematige bediening zonder fysieke modelspoorhardware.

Adapters vertalen JCS-commando's en -events naar het protocol van de betreffende centrale en terug. `JCSCommandStation` stuurt ontvangen events door naar geregistreerde listeners en andere toepassingsonderdelen die deze nodig hebben. De Märklin-, ECoS- en Intellibox-implementaties delen het beheer van de verbindingslevenscyclus.

## Domeinmodel en persistentie

Het persistentiemodel beschrijft fysieke en logische objecten van de modelspoorbaan. Locomotieven, accessoires, sensoren, blokken, routes, tegels, command stations en stations zijn vastgelegd in entity-klassen in `jcs.entities`. Een station groepeert blokken en slaat vertrekbeleid op, zoals een minimumaantal locomotieven en FIFO-volgorde. Routes verbinden blokken via rijwegen en kunnen accessoirecommando's bevatten.

`PersistenceFactory` levert de applicatie een `PersistenceService`. De meegeleverde implementatie is `H2PersistenceService`, met een H2-database als opslag. De database bewaart baanplan, hardwareconfiguratie en bedrijfsinstellingen, zodat deze bij een volgende start van JCS beschikbaar zijn. Databaseaanmaak, schemaupdates en hulpprogramma's voor back-up en herstel staan in `jcs.persistence` en `jcs.persistence.util`.

## Autopilot-runtime

`RailController` beheert de automatische modus en maakt een `Dispatcher` aan voor iedere locomotief die op de baan is geplaatst. Elke dispatcher beheert de runtime-status van één locomotief en doorloopt een state machine. De states behandelen onder andere het voorbereiden en reserveren van een route, vertrekken, rijden, naderen, remmen, aankomen, wachten en doorrijden door een blok.

`RouteManager` zoekt mogelijke routes en controleert of bestemmingen en routes bruikbaar zijn. Deze controles omvatten bezetting, trein- en bloklengtes wanneer die zijn ingesteld, pendeltoestemming en route-reserveringen. Ook coördineert de RouteManager wisselcommando's en geschatte schakeltijden.

`SensorMonitor` ontvangt sensorevents en stuurt relevante events door naar dispatchers. De state machine gebruikt de Enter-sensor om te detecteren dat een trein het bestemmingsblok binnenrijdt en de In-sensor om te bevestigen dat de trein volledig in het blok staat. JCS vereist twee terugmeldsensoren per blok, één aan elk uiteinde; de rollen Enter en In zijn afhankelijk van de rijrichting. De sensormonitor detecteert ook ghost-situaties en speelt een rol bij herstel nadat de verbinding met het command station is teruggekeerd.

## Events en besturingsstroom

Besturingsverzoeken gaan van de interface of Autopilot via `JCSCommandStation` naar de juiste controller en hardwareadapter. Events gaan via listeners en queues terug, zodat de interface en Autopilot kunnen reageren op sensorwijzigingen, locomotiefstatus, accessoirestatus, stroom en verbindingswijzigingen.

Deze grens houdt de modelspoorlogica en de interface onafhankelijk van protocolgegevens. Ondersteuning voor een nieuw command station wordt toegevoegd door de relevante controllerinterfaces te implementeren en de adapter in de command station-configuratie te registreren.

## Belangrijkste implementatiegebieden

| Package | Verantwoordelijkheid |
|---|---|
| `jcs.ui` | Swing-vensters, baanweergave, bediening en instellingen |
| `jcs.commandStation` | Applicatiefacade en controllerinterfaces |
| `jcs.commandStation.automation` | Autopilot, dispatchers, routekeuze en sensormonitoring |
| `jcs.commandStation.marklin`, `esu`, `loconet`, `dccex`, `hsis88`, `virtual` | Hardware- en protocoladapters |
| `jcs.entities` | Persistent modelspoor- en configuratiemodel |
| `jcs.persistence` | Persistentieservice en H2-implementatie |

