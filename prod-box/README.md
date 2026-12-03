# prod-box

This folder of the Shepherd repo is the box's `/opt/shepherd`, file for file. `./install-box`, run
from a checkout of the repo, pushes it there and replaces the box's copy whole at every push. So
nothing in `/opt/shepherd` is edited on the box: a change is made in the repo and pushed. The one
file here that is not in the repo is `.env`, which `install` writes on the box.

What each script does, its arguments and its environment are in its own comment header.

- The box is set up and run as the guide says: https://mvysny.github.io/shepherd-traefik/operate/
- Shepherd's sources: https://github.com/mvysny/shepherd-traefik
