# Using JCS

This concise guide describes the steps for setting up a layout in JCS, from choosing a command station to running trains.

## Table of contents

- [Before you begin](#before-you-begin)
- [1. Choose and connect a command station](#1-choose-and-connect-a-command-station)
- [2. Add locomotives](#2-add-locomotives)
- [3. Add accessories](#3-add-accessories)
- [4. Draw the layout](#4-draw-the-layout)
- [5. Link tiles to physical accessories and sensors](#5-link-tiles-to-physical-accessories-and-sensors)
- [6. Configure blocks](#6-configure-blocks)
- [7. Generate and review routes](#7-generate-and-review-routes)
- [8. Configure stations (optional)](#8-configure-stations-optional)
- [9. Back up your settings](#9-back-up-your-settings)
- [10. Test manual control](#10-test-manual-control)
- [11. Start automatic operation](#11-start-automatic-operation)

## Before you begin

Make sure the model railway, command station and feedback hardware are available. JCS supports, among others, Märklin CS2/CS3, ESU ECoS and Uhlenbrock Intellibox2. Connection settings depend on the hardware you use. See the [interface guide](INTERFACES.md) for details.

Plan the layout before you start:

- At least two blocks are required to generate routes.
- **Every block requires two feedback sensors**, one at each end. JCS calls these the **Enter** and **In** sensors. Enter detects when a train enters the block; In confirms that it has reached the other end and is fully inside the block. Which physical sensor serves as Enter or In depends on the direction of travel.
- Keep turnouts outside blocks. A block is a section of track where one train can stand without obstructing other routes.
- Make a note of the addresses of locomotives, turnouts, signals and feedback sensors.

## 1. Choose and connect a command station

Open the command station settings and choose the type of station that controls your layout.

Enter the connection details (for example, the network address and port or the serial port). If needed, set the correct station as the default and connect to it.

If feedback is provided through a separate interface, such as an HSI-S88, configure that interface as well.

Intellibox2 example:

![Intellibox2 command station](assets/commandStationIntellibox.png)

Märklin CS3 example:

![Märklin CS3 command station](assets/commandStationCs3Connected.png)

Click **Activate** to activate the selected command station in JCS. Then click **Update Feedback Sensors** to create the feedback sensors in JCS.

Before continuing, check that JCS shows the command station as connected.

![Command station connected](assets/commandStationConnected.png)

After activation, JCS connects to the selected command station. If the connection is lost, JCS will automatically try to reconnect.

![Command station disconnected](assets/commandStationReConnecting.png)

## 2. Add locomotives

Open the locomotive settings. Import locomotives from the command station if it supports this, or create them manually. Check each locomotive's address, name, decoder and command station assignment, and available functions or image. Enter train length or commuter settings if you use them.

Enter locomotives manually:

![Enter locomotives manually](assets/locoSettingsManual.png)

Import locomotives from the command station: locomotives can be imported automatically from ESU ECoS and Märklin CS2/CS3 command stations.

![Import locomotives](assets/locoSettingsSynch.png)

For automatic operation, the locomotive record in JCS must match the locomotive physically on the track. Check the address before running it.

## 3. Add accessories

Open the accessory settings. Import accessories if the command station supports this, or create them manually. Add at least the turnouts and signals used in the layout. Check the address and protocol and, for signals, the type. Set the turnout switching time where applicable.

Set up accessories manually, including the address of a turnout or signal:

![Set up accessories manually](assets/accessoriesManual.png)

Import accessories from the command station: accessories can be imported automatically from ESU ECoS and Märklin CS2/CS3 command stations.

![Import accessories](assets/accessoriesSynch.png)

## 4. Draw the layout

Open the layout editor and draw the schematic track plan using track tiles, blocks, turnouts, sensors and signals. Make the drawing match the physical railway: adjacent tiles should show the correct connections, and blocks should represent usable sections of track. Use edit mode (Ctrl+E) when needed.

Place the two sensor tiles for each block at the physical ends they represent. Add tiles for accessories such as turnouts and signals so you can link them in the next step. Make regular backups using **File → Backup**.

![Draw the layout](assets/jcsEditLayout.png)

## 5. Link tiles to physical accessories and sensors

A tile is the graphical representation of a component; it is not yet linked to the physical equipment. Right-click the tile, open its properties and select the corresponding accessory or sensor. Repeat this for every turnout, signal and sensor tile.

![Turnout properties](assets/turnoutProperties.png) ![Signal properties](assets/signalProperties.png) 

The Sensor Monitor makes it easier to link sensors. It shows which sensor address or name becomes active. Activate one sensor on the railway and see which entry changes in JCS.

![Sensor Monitor](assets/sensorMonitor.png)

Then link that entry to the correct tile. Repeat this one sensor at a time to avoid mixing up addresses. Test accessories from JCS and check that the physical turnout or signal responds.

![Sensor properties](assets/sensorProperties.png)

## 6. Configure blocks

Open the properties of each block. Assign the **two required sensors** to the block and set their Enter/In roles and direction mapping. Both sensors are required for automatic operation; one sensor per block is not sufficient. You can link the sensors automatically using the **Link** button.

If applicable, also assign the signals that protect or control the block. Set block properties such as its name and length. Enter realistic train and block lengths if you use the length check. JCS skips the check if either value is zero.

![Block properties](assets/blockProperties.png)

Click **Home** on the main screen to open the control screen. Right-click a block to set properties such as waiting times and permissions. You can also use this screen to assign a locomotive to a block before automatic operation.

![Block assignments](assets/blockAssignments.png)  ![Block waiting times](assets/blockWaitTimes.png)  ![Block permissions](assets/blockPermissions.png)

## 7. Generate and review routes

In edit mode, click the **Route** button. The route panel appears on the right side of the screen.

![Route button](assets/routeButton.png) 

Click **Trace** in the route panel to generate routes from the layout. Click a route in the panel to show its path on the layout. The departure block is shown in green and the destination block in purple.

![Show route](assets/layoutEditSelectRoute.png)

Review and configure the generated routes in the route dialog (**Menu → Settings → Driveways**). There you can see which turnouts JCS will switch. You can also set permissions and, where applicable, the signal aspects to display.

![Route details](assets/drivewayDetails.png)

![Route turnouts](assets/drivewayCommands.png)

![Route signal](assets/drivewaySignal.png)

## 8. Configure stations (optional)

If you use station operation, group the relevant blocks into a station and configure its departure policy, such as the minimum number of locomotives and departure order, if those settings are available.

![Station](assets/stationStation.png) 

Check that the station contains the intended blocks and that its rules match the desired waiting time and departure order.

![Station blocks](assets/stationMembers.png)

## 9. Back up your settings

JCS stores its configuration in a database. Use **File → Backup** to create a backup before making significant changes or upgrading.

![Backup](assets/jcsBackup.png)

Use **File → Restore** to restore a database backup. JCS will then restart.

![Restore](assets/jcsRestore.png)

![JCS shutdown after restoring a backup](assets/jcsQuitAfterRestore.png)

## 10. Test manual control

Test the hardware manually before running trains automatically. Open a locomotive's driver cab by double-clicking the locomotive in the locomotive list. Check that it moves at low speed and that its functions work.

![Driver cab](assets/jcsDriverCab.png)

Click a turnout or signal in the layout to test accessory control. Also check that the Sensor Monitor responds to every feedback sensor and that block occupancy on screen matches the position of the physical train.

![Block with an assigned locomotive](assets/blockPropertiesWithLocAssigned.png)

## 11. Start automatic operation

Place each locomotive physically in a known block and assign it to that block in JCS. Check the displayed direction and, if necessary, use the block controls to correct the arrival side or direction. Confirm that both sensors and the block state match the train's position.

Switch on **AutoPilot** to enable automatic operation. JCS assigns a dispatcher to each locomotive on the layout. Start a locomotive from the block menu, or use **Start All Locomotives** when the layout is ready. Monitor the dispatcher list and layout: reserved routes and block states show what JCS is doing.

![AutoPilot enabled](assets/autopilotOn.png)

Start with a small number of locomotives and observe a complete move from one block to another. To start one locomotive, right-click the block containing it and select **Start Locomotive**. Only that locomotive will start moving.

Stop automatic operation if the selected route, sensor response or occupancy is unexpected. First correct the layout, sensor link, route or locomotive assignment.

![All locomotives running](assets/allLocosRunning.png)
