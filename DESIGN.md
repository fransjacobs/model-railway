# JCS Architecture

## Purpose and scope

JCS (Java Central Station) is a desktop application for monitoring and controlling a model railway. It supports manual locomotive and accessory control, layout visualization, sensor feedback, and automatic operation through Autopilot.

This document describes the architecture in the supplied source snapshot. It replaces the earlier requirements draft, which described the intended system rather than the implementation.

## Architectural overview

JCS is organized around a Swing user interface, a command station facade, hardware-specific controller adapters, a persistent domain model, and the Autopilot runtime.

```mermaid
flowchart TD
  App["JCS startup"] --> UI["Swing user interface"]
  UI --> Facade["JCSCommandStation facade"]
  Auto["Autopilot RailController"] --> Facade
  Facade --> Roles["Decoder, accessory, and feedback controllers"]
  Roles --> Adapters["Hardware-specific adapters"]
  Adapters --> Stations["Physical or virtual command stations"]
  Adapters --> Events["Sensor, locomotive, accessory, power, and connection events"]
  Events --> Facade
  Facade --> UI
  Events --> Monitor["Autopilot SensorMonitor"]
  Monitor --> Auto
  UI --> Store["PersistenceService / H2 database"]
  Auto --> Store
```

## Application and user interface

`jcs.JCS` initializes the application, persistence service, command station facade, and main window. The desktop interface is built with Swing. `JCSFrame` coordinates the main screens and menus; layout panels and tiles display and edit the schematic track plan. Dialogs and settings panels manage command stations, locomotives, accessories, blocks, stations, routes, and display preferences.

The interface issues control requests through `JCSCommandStation` and listens for events that update the layout, sensor monitor, locomotive views, and status displays. It does not communicate directly with each hardware protocol implementation.

## Command station boundary

`JCSCommandStation` is the application facade between the interface, Autopilot, and command station controllers. It provides a shared API for locomotive decoder control, accessory control, and feedback. The corresponding controller interfaces are `DecoderController`, `AccessoryController`, and `FeedbackController`.

`ControllerFactory` creates controller implementations from the saved command station configuration. A command station adapter can implement one or more controller roles. For example, DCC-EX controls locomotives and accessories, while HSI-S88 supplies feedback sensors as a separate interface. Capability flags in the configuration describe which functions an adapter provides.

The supplied default database configuration includes:

- Märklin Central Station 2/3 over the network.
- ESU ECoS over the network.
- Uhlenbrock Intellibox 2 using LocoNet over a serial connection.
- DCC-EX using a network or serial connection.
- HSI-S88 over a serial connection for feedback.
- A Virtual Command Station for software-based operation without physical railway hardware.

Adapters translate between JCS commands/events and each station's protocol. `JCSCommandStation` dispatches incoming events to registered listeners and the parts of the application that need them. Connection lifecycle management is shared by the Märklin, ECoS, and Intellibox implementations.

## Domain model and persistence

The persistent model represents physical and logical railway objects. Locomotives, accessories, sensors, blocks, routes, tiles, command stations, and stations are represented by entity classes in `jcs.entities`. A station groups blocks and stores departure policy such as a minimum locomotive count and FIFO ordering. Routes connect blocks through driveways and can include accessory commands.

`PersistenceFactory` provides the application with a `PersistenceService`. The supplied implementation is `H2PersistenceService`, backed by an H2 database. The database stores layout data, hardware configuration, and operating settings so they can be restored when JCS starts again. Database creation, schema updates, and backup/restore utilities live in `jcs.persistence` and `jcs.persistence.util`.

## Autopilot runtime

`RailController` manages automatic mode and creates a `Dispatcher` for each locomotive placed on the layout. Each dispatcher owns the runtime state for one locomotive and advances it through a state machine. States cover preparing and reserving a route, departing, running, approaching, braking, arriving, waiting, and passing through a block.

`RouteManager` finds candidate routes and checks whether destinations and routes are usable. The checks include occupancy, train and block lengths when configured, commuter permissions, and route reservations. It also coordinates turnout commands and estimated switch times.

`SensorMonitor` receives sensor events and routes relevant events to dispatchers. The state machine uses the Enter sensor to detect a train entering its destination block and the In sensor to confirm that the train is fully inside. JCS requires two feedback sensors per block, one at each end; their Enter/In roles depend on the direction of travel. Sensor monitoring also detects ghost conditions and participates in recovery after command station connectivity is restored.

## Event and control flow

Control requests flow from the interface or Autopilot through `JCSCommandStation` to the appropriate controller and hardware adapter. Events travel back through listeners and queues so the interface and Autopilot can react to sensor changes, locomotive state, accessory state, power, and connection changes.

This boundary keeps railway behavior and user interface code independent of protocol details. New command station support is added by implementing the relevant controller interfaces and registering the adapter in the command station configuration.

## Main implementation areas

| Package | Responsibility |
|---|---|
| `jcs.ui` | Swing windows, layout display, controls, and settings |
| `jcs.commandStation` | Application facade and controller interfaces |
| `jcs.commandStation.automation` | Autopilot, dispatchers, route selection, and sensor monitoring |
| `jcs.commandStation.marklin`, `esu`, `loconet`, `dccex`, `hsis88`, `virtual` | Hardware and protocol adapters |
| `jcs.entities` | Persistent railway and configuration model |
| `jcs.persistence` | Persistence service and H2 implementation |

