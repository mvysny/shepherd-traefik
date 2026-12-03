# Shepherd-web

The admin: the Vaadin web UI, the control API `shepherd-cli` calls, and the backend under
`backend/` that runs the box's projects and builds.

## Running in dev mode

Run `Main.kt/main()` and pass in the "dummy" program argument, to run the app in dev mode.
In dev mode, the backend runs on a box of its own in a temp folder, with no Docker
(`Services.newFake()`): one project, built once and running, and the admin logged in.
