# Fixed speed cameras, by country

Lists of the fixed speed cameras marked on OpenStreetMap, prepared by
[`tools/speedcams.py`](../../tools/speedcams.py) and downloaded by the app when speed camera alerts are on.

**Data © OpenStreetMap contributors**, available under the
[Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/): see
[openstreetmap.org/copyright](https://www.openstreetmap.org/copyright). These files are a derived database and
stay under the ODbL; the GPL-3.0 of the rest of the repository does not apply to them.

The data is incomplete and may be out of date. The date of the OpenStreetMap data is in the first line of
each file, the format in the header of the script. To correct a camera, edit it on
[openstreetmap.org](https://www.openstreetmap.org/): it arrives here at the next update.

Phones never query Overpass: its usage policy discourages using the public servers as the backend of an app.
The script asks once per country, one country at a time, and a GitHub workflow runs it once a month.
