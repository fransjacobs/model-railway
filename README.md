# JCS - Java Central Station

🌐 **[Lees deze README in het Nederlands](LEESMIJ.md)**

🎯 *An open-source project for model railway automation.*

[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](#license)  
[![Latest stable release](https://img.shields.io/github/v/release/fransjacobs/model-railway)](https://github.com/fransjacobs/model-railway/releases/latest)  
[![GitHub issues](https://img.shields.io/github/issues-raw/fransjacobs/model-railway)](https://github.com/fransjacobs/model-railway/issues) <br>
[![Model Railroad Automation](https://img.shields.io/badge/Model_Railroad-Automation-blue)]()  
[![Java CI with Maven](https://github.com/fransjacobs/model-railway/actions/workflows/maven.yml/badge.svg?branch=master)](https://github.com/fransjacobs/model-railway/actions/workflows/maven.yml)  
[![GitHub last commit](https://img.shields.io/github/last-commit/fransjacobs/model-railway)]()
[![Build and publish release](https://github.com/fransjacobs/model-railway/actions/workflows/release.yml/badge.svg)](https://github.com/fransjacobs/model-railway/actions/workflows/release.yml)

## 🚂 About

JCS (Java Central Station) is an *open-source* project that brings model railways to life through software.  

I started this project out of curiosity: to learn, to have fun and to see how far I could take model railway automation without relying on closed commercial systems.

It has since grown into a complete application that lets you:

- Draw a layout and run trains under *manual* or *automatic* control.
- Connect to supported hardware, including Märklin CS2/CS3, ESU ECoS, Uhlenbrock Intellibox2, DCC-EX and HSI-S88.
- Run trains in Autopilot mode or control them manually from the Driver Cab.
- Monitor live feedback from sensors and turnouts on your layout.
- Experiment without hardware using the Virtual Command Station.
- View remote screens from command stations that support VNC.

The goal is to offer an *open*, extensible and easy-to-use project for anyone who enjoys tinkering with trains and code. 🚉✨

## 📄 User manual

This concise [user manual](usage.md) describes how to set up your layout and control trains with JCS.

The [wiki](https://github.com/fransjacobs/model-railway/wiki) is a work in progress.

## 🎯 Why this project?

Many commercial model railway automation systems feel like a **black box**: they can be closed and rigid, and may offer more functionality than I need for my hobby layout.  

I started **JCS** because I wanted to:

- **Learn by building**.
- **Experiment freely** with new ideas.
- Above all, **have fun running trains**! 🚂✨  

By making JCS *open source*, I also hope to **inspire** other hobbyists:

- Tinkerers who want to look under the hood.
- Builders who want to add their own features.
- Anyone looking for a free and flexible solution for a model railway.  

## ✨ Key features

- **Command station and interface support**: Connect to Märklin CS2/CS3, ESU ECoS, Uhlenbrock Intellibox2 (LocoNet), DCC-EX and HSI-S88.
- **Layout editor**: Design tracks, blocks and sensors using the graphical editor.
- **Automatic operation**: Let Autopilot handle routing and block management.
- **Manual control**: Drive trains using the built-in Throttle/Driver Cab.
- **Live overview**: Monitor feedback from sensors, turnouts, signals and blocks.
- **Virtual Command Station**: Experiment on screen without connecting hardware.
- **Remote access**: Use the built-in VNC viewer with Märklin CS3 and ESU ECoS systems.

> Whether you prefer Autopilot or manual control, JCS brings your model railway to life!

## 🖼️ Screenshots

### Main screen
![MAIN_SCREEN](assets/mainscreen.png)

### Track layout editor
![MAIN_SCREEN_EDIT](assets/mainscreen-edit-layout.png)

### Feedback sensor monitor
![SENSOR_MONITOR](assets/sensor_monitor.png)

### Locomotive control dialog
![DRIVER_CAB](assets/drivercab-dialog.png)

### Main screen with a VNC connection to a Märklin CS3
![Main screen with VNC connection](assets/mainScreen-VNC.png)

### Command station settings for Märklin CS3
![COMMAND_STATION_SETTINGS](assets/command-station-CS3.png) 

## ⚙️ Supported command stations and interfaces

JCS supports a range of command stations and feedback interfaces for commercial and DIY model railway setups:

- **[Märklin CS3](https://www.marklin.nl/producten/details/article/60216)**  

- **[Märklin CS2](https://www.marklin.nl/producten/details/article/60215)** — [Protocol documentation](http://streaming.maerklin.de/public-media/cs2/cs2CAN-Protokoll-2_0.pdf)  

- **[ESU ECoS](https://www.esu.eu/)** — [ESU protocol documentation](https://github.com/cbries/railessentials/blob/master/ecoslibNet48/Documentation/ecos_pc_interface3.pdf) — [Community protocol specification](https://github.com/TabalugaDrache/TCPEcos/files/13458970/Netzwerkspezifikation_2023.pdf)  

- **[Uhlenbrock Intellibox2](https://www.uhlenbrock.de/de_DE/produkte/prodarch/I1F5AE2E-001.htm!ArcEntryInfo=0004.61.I1F5AE2E)** — [LocoNet Personal Edition documentation](https://www.digitrax.com/support/loconet/loconetpersonaledition.pdf) 

- **[DCC-EX](https://dcc-ex.com)**  

- **[HSI-S88](https://www.ldt-infocenter.com/dokuwiki/doku.php?id=en:hsi-88-usb)** — or use the [DIY version](https://mobatron.4lima.de/2020/05/s88-scanner-mit-arduino)  

## 🔧 Current status & roadmap

JCS is under active development. Follow progress, report issues or suggest features on the [GitHub Issues page](https://github.com/fransjacobs/model-railway/issues).

Current focus areas:

- Improving the user experience and documentation
- Improving train driving behaviour and the GUI
- Adding support for more hardware
- Improving internationalisation (multilingual support)
- Expanding unit test coverage  

## 🎮 Want to try it yourself?

You are welcome to try JCS!  

Before you begin, make sure your layout meets a few requirements:

- Each block must have **two feedback sensors**: an Enter sensor and an In sensor.  
- A **turnout** must not be part of a block.  
- Your layout must contain **at least two blocks**.  

Once your layout is ready, see the [user manual](usage.md) to learn how to set it up and try Autopilot or manual driving with the Driver Cab.

### 💾 Download a prebuilt release

Download the [latest stable release](https://github.com/fransjacobs/model-railway/releases/latest). The release badge above shows its version. Release candidates and older versions are available in the [full release history](https://github.com/fransjacobs/model-railway/releases).  

- Release notes and downloads for each version are listed on its GitHub release page.  
- JCS is packaged with its dependencies and a Java Runtime Environment (JRE).

### 🏗 Build from source

If you prefer to build JCS yourself:  

- See [BUILDING.md](BUILDING.md) for **complete build instructions**, including required libraries, Maven commands, and troubleshooting tips.  
- Building from source is recommended if you want to try the latest development version of JCS.  

### ⚙️ Setup and usage

Get started quickly with JCS using the following resources:

- **User manual**: [usage.md](usage.md) — Step-by-step instructions for setting up your layout and running trains.  
- **Driving and Automation Guide**: [DRIVING.md](DRIVING.md) — Learn how to control trains manually or with Autopilot.  
- **Interface Documentation**: [INTERFACES.md](INTERFACES.md) — Detailed information about connecting command stations, sensors, and blocks.  

> Tip: Start with a small layout and a few trains to explore the features before scaling up to larger layouts.

## 🤝 Contributing

Contributions are **always welcome**! You can help by:

- Reporting bugs on the [GitHub Issues page](https://github.com/fransjacobs/model-railway/issues)  
- Suggesting new features or improvements
- Submitting pull requests with fixes or enhancements
- Getting in touch with questions or feedback
- Supporting development through the coffee link above

Your input helps make JCS better for everyone.  

## 📄 License

This project is licensed under the **Apache License 2.0**.  
See the [LICENSE](LICENSE) file for full details.  

## 🙌 Contributors

Many thanks to everyone who supports this project!  

<table>
<tr>
    <td align="center">
        <a href="https://www.buymeacoffee.com/fransjacobs" target="_blank">
            <img src="https://cdn.buymeacoffee.com/buttons/default-orange.png" alt="Buy me a coffee" height="41" width="174"/>
        </a>
        <br />
        <sub>Support development and keep the trains running!</sub>
    </td>
</tr>
</table>

I hope this project inspires you to **experiment, tinker, and have fun with model trains and code!**  


## 📜 Copyright 2018–2026 Frans Jacobs

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software **without restriction**, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

**THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND**, express or implied, including but not limited to the warranties of merchantability, fitness for a particular purpose, and non-infringement. In no event shall the authors or copyright holders be liable for any claim, damages, or other liability, whether in an action of contract, tort, or otherwise, arising from, out of, or in connection with the Software or the use of the Software.

> Thank you for being part of the JCS community — every contribution, suggestion, or cup of coffee helps keep this hobby project alive! 🚂✨
