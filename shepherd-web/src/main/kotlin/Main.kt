package com.github.mvysny.shepherd.web

import com.github.mvysny.vaadinboot.VaadinBoot

var devMode = false

fun main(args: Array<String>) {
    if (args.getOrNull(0) == "dummy") {
        // perfect for development
        println("!!!!!! RUNNING IN DEVELOPMENT MODE !!!!!")
        println("!!!!!! LOGIN WITH mavi@vaadin.com with password 'admin'")
        // a default admin is created, login mavi@vaadin.com with password 'admin'
        devMode = true
        Services.newFake()
    }
    // The admin runs on the box's host: Traefik, shepherd-cli and the doctor reach it over loopback,
    // which no container reaches (R_bridge).
    VaadinBoot().localhostOnly().run()
}
