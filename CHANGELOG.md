# 2.1.0
* [Client]
  * New advanced option to control narrator loading
  _This is primarily designed as an debug option for Linux based systems that don't have the required libraries installed_

# 2.0.1
* [Client]
  * Fix `has multiple constructors` warning
  * Fully prevent reverse DNS lookup

# 2.0.0
* Login Protocol
  * Now uses v2 which adds support for multiple keys
  * Clients still support v1
* [Client]
  * Keys are now rotated and expired
    * by default they will be rotated after 100 days and expired after and additional 37 days
* [Server]
  * Changed default value of `keys.max-keys-per-player` to `5`
    > _As clients now rotate keys the server needs a bit more space to store them_

# 1.10.0
* Updated to 26.4
* Added control over the fetching of global public keys
  * New common override option `global-public-keys.fetching.enabled`
  * Keys will no longer be fetched on servers if `enforce-secure-profile` is disabled because they will never be used anyway
    * Can be controlled with `global-public-keys.fetching.disable-if-possible`
* [Client]
  * Added controls for new "Signaling"
    * Available options: On (like in Vanilla), Disable when not needed (Default), Off
    * "when not needed" currently means when you don't use the friends list
  * LAN Server Detection
    * Added option to disable LAN server detection
    * Improvements when preferring IPv6 addresses
* [Server]
  * Migrated `disable-legacy-query-handler` to overwrite the new `enable-legacy-status​` server property
* Improved internal configuration logic

# 1.9.2
* Fix client classloading crash when modmenu is not present

# 1.9.1
* Fix default modmenu layout when compating title screen
* Updated dependencies

# 1.9.0
* Updated to 26.3
* Cache new `discovery` endpoint
* Prevent duplicate fetching of global public keys
* [Client]
  * Added advanced option to immediately show screens

# 1.8.0
* Updated to 26.2
* [Client]
    * Reposition configuration button in Online settings
      > _The Online settings screen got reworked and the button was no longer easily accessible_
    * New advanced options
        * Compact the title screen (reposition elements / remove redundant buttons)
          > _This was added due to the addition of the friends button_
        * "Lock down"
          > _There are now so many network related settings that it can get quiet tedious configuring them all_
* [Server]
    * Rate-limiting now correctly handles IPv6 ULA
* Removed legacy configuration directory migration
* Minor performance improvements and tweaks

# 1.7.1
* [Client]
    * Fix realms not being displayed as expected
* Updated dependencies

# 1.7.0
* [Client] Added
    * `force-secure-skin-download`: Forces the skin to be downloaded using a secure (https) connection

# 1.6.1
* Fixed header rendering of configuration screen

# 1.6.0
* Updated to 26.1

# 1.5.0
* [Server] Added 
    * `disable-legacy-query-handler`
    * `log-connection-init-ips`
* [Client] Reconfigure some initial option values to be less annoying
* Improve compatibility with other mods

# 1.4.0
* Replaced default implementation of `UserNameToIdResolver` (`usercache.json`) with a better alternative that is more efficient and prevents cache corruption
* Fix NPE when a new user intially joins a server
* Added safety check for player name validation

# 1.3.0
* [Client] Added more configuration options for UserAPI
    * Can now be completely replaced by a dummy
* [Server] Added `force-disable-enforce-secure-profile`
* Correctly handle account name changes
* Improved logging

# 1.2.1
* Disabled useless server related network traffic
    * Enabled `block-address-check` by default as this causes laggy reverse DNS lookups when using literal IPs
    * Prevent legacy server status ping for servers running 1.6.4 or lower

# 1.2.0
* Rework cleanup behavior of expiring cached values (e.g. game profile information)
    * now always executed when first accessed
    * now persisted in the correct order (newest = at the end)
    * should be much faster
    * _NOTE:<br/>This MIGHT remove some cached values from previous versions. The cache will automatically be rebuilt over time._
* Improved command
    * Keys are now truncated at the start (e.g. `...f55112bb38e1d9d0`)
        * Previously they were truncated at the end - which always showed the same `302a300506032b65...`
    * Highlight player names in the chat with heads when possible
* Various cleanups and optimizations

# 1.1.1
* Fix crash when no mod state directory is present

# 1.1.0
* Moved `.authback` directory to `.mods/authback` for a cleaner game directory
* Prevent signature validation crash when servers send an empty signature
    * The error itself is unrelated to the mod but it's frequently encountered when using it and spams the log

# 1.0.0
* Updated to 1.21.11

_Initial stable release after finding no problems during testing_

# 0.4.0
* Make it possible to join to a server during an outage when the mod was previously not installed
    * A temporary GameProfile will be created that lacks any profile properties
        * Properties related content like skins will not work

# 0.3.2
* Improve logging

# 0.3.1
* Fixed crash because expected external libraries are not present

# 0.3.0
_Initial preview release_
