# JCS Quick Setup Guide

***

## Get Started driving your Trains automatically

This guide explains how to configure JCS for a layout and automatically run trains.
For the purpose of this guide the following Layout is used.
![Test Layout](assets/testlayout.png)

This layout consists of 4 blocks and 2 turnouts. Each block requires two feedback sensors, one at each end. In JCS these are used as the **Enter** and **In** sensors. The Enter sensor (also called the arrival sensor) detects that a train is entering the block. The In sensor (also called the arrived or occupied sensor) confirms that the train has reached the far end and is fully in the block. Which physical sensor serves as Enter or In depends on the direction of travel.

A block is a section of track that can hold one train without obstructing other routes. JCS automatic driving requires both sensors to be linked to the block.

## Drawing the Layout

When JCS is started, select the Edit button to enable edit mode, or press **Ctrl+E**.
![Start Edit](assets/startedit.png)

JCS will show the Edit Layout Screen
![Start Edit](assets/layoutedittoolbar.png)

The Toolbar has the most common elements to draw a layout. A layout consist out of tiles. A Tile mimics a component like a straight, sensor, block etc.
Use the __+__ button to add a tile on the canvas. The Bin button will delete a tile.
Rightclick on a tile to see properties or rotate or flip if applicable.
When a tile is selected it can be dragged to the right position. Tiles are automatically saved. The example looks like this when all tiles are placed on the canvas.

![Start Edit](assets/layoutedit1.png)

## Pysical vs schematic Layout

The below picure shows the physical layout side by side with the schematic layout.
![LAYOUT_OVERVIEW](assets/TestLayoutSideBySide.png?raw=true)

### Configuring Accessories and Sensors

The next step is to configure the Accessories and Sensors.
Accessories, Sensors and Locomotives are always linked to a Command Station.

#### Step 1 selecting the Default Command Station

For this guide the [DCC-EX](https://dcc-ex.com) Command Station is used. Feedback via [DCC-EX](https://dcc-ex.com) is not yet supported, see [issue 59](https://github.com/fransjacobs/model-railway/issues/59), hence the [HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb) is used for Sensor feedback.
Use the cog button or via Menu -> Tools Command Stations to show the Command Station Dialog.

![Setup DCC-EX](assets/command-station-DCC-EX.png)

Use the Refresh button on the right side of the Serialport dropdown menu to refresh
connected serial ports. In this example the [DCC-EX](https://dcc-ex.com) is connected via the "ttyACM0" port.

Set the [DCC-EX](https://dcc-ex.com) Command Station as __Default__ and __Enabled__.
The Test Button can be used to check whether the connection can be established.

##### Setup the Feedback module(s)

In the Command Station Dialog select the [HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb) in the Command Stations dropdown menu.

![Setup HSI-S88](assets/command-station-HSI-S88.png)

Do __*NOT*__ set the [HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb) as *Default*, as the default Command Station is supposed to put the power on the Track.
However set the [HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb) __Enabled__. The [HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb) is connected via the "ttyACM1" port.

For the Feedback Interface like the [HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb) the number of connected S88 modules has to be specified. Set the Channel to which the S88 module(s) is/are connected and the number of Modules.
In this case one S88 module, connected to Channel 0 is used.
Click on __*Re-create Sensors*__ button to create the sensors in the system.

### Step 2 create Accessories

The Test track has two turnouts which can be added using the Accessory Dialog. This Dialog can be opened via Settings (Mac) or Menu -> Tools -> Options.
To Add a new Accessory click on the __+__ button. For a Turnout choose the right Turnout type in the __*Type*__ dropdown menu.

![Edit Accessory](assets/accessory-edit.png)

To save the Accessory click the Save Button. When save the Accessory will appear in the list on the left side. This List can be filtered using the 3 radio buttons on top (All, Turnouts, Signals).

### Step 3 add Locomotives

As we are in the options Dialog let's also add the Locomotives. In this Example two locomotives used. For both locomotives an icon is already put in a subdirectory .../jcs/images.

![Edit Locomotive](assets/locomotive-edit.png)

For Autopilot to reverse a locomotive when it cannot find a usable route in its current direction, select the __Commuter__ checkbox for that locomotive and enable __Allow Direction Change__ on the block it is leaving. The Commuter setting alone does not permit a reversal. A locomotive that is not marked as a commuter is not automatically reversed by Autopilot.

### Step 4 Link sensors to their graphical representation

JCS tracks locomotive positions by monitoring the feedback sensors on the layout. Link both sensors for every block to their physical sensors and to the correct positions in the schematic layout. As a train enters a block, the **Enter (arrival) sensor** detects it. The **In (arrived/occupied) sensor** detects that it has reached the far end and is fully inside the block. Both sensors are required for automatic driving. An active sensor marks the block as occupied, so Autopilot will not select it as a free destination.
To link a Sensor, right click on a sensor.

![Sensor popup](assets/sensor-popup.png)

Click on Properties and select the pysical sensor.

![Select Sensor](assets/select-sensor.png)

If you do no exactly know which sensor is at this location, you can use the Sensor Monitor. Click on the Sensor Monitor button to activate.

![Sensor Monitor Button](assets/sensor-monitor-button.png)

The Sensor Monitor will appear. When the sensor is activated (pre condition is that the HSI-S88 is connected), it will be visible in the Sensor Monitor as active.

![Sensor Monitor](assets/sensor-monitor-sensor1-active.png)

Select the Sensor with the right name in Sensor Properties dialog. Repeat this for all sensors in the layout.

### Step 5 Link Accessories to the pycisl ones

Like the Sensor also accessories __must__ be linke to their pysical counterpart.
Right click on the Accessory and select properties.

![LINK_ACCESSORY](assets/link_accessory.png)

### Step 6 Trace the layout

Trace the layout. This will generate all the driveways from block to block. Click on the __*Trace*__ button.

![Show Routes](assets/routes-dialog-empty.png)

Left of the Main JCS Window the Routes Dialog will Appear.
Click in the __*Trace*__ Button in the *Routes Dialog* to generate all possible routes.

![Empty Routes](assets/routes-dialog-traced.png)

When a route is selected in the list it is displayed in the main screen.

### Step 7 Configure the Blocks

Configure the Block properties. For every Block a name __must__ be filled in. Sensors must be linked to a block. The side of the Block with the __Bold__ line is the __+__ (plus) side of the Block. The Sensors can be automatically linked by using the __*Auto Link*__ Button.
Notice: when the Sensors do not link to the block, the sensors are usually not linked to a pysical sensor.

![Empty Routes](assets/block-properties.png)

After all these settings are done a restart of JCS is strongly advised.

## Driving

[DRIVING](DRIVING.md)
