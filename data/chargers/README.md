# Car charging stations, by country

Lists of the car charging stations on OpenStreetMap, prepared by [`tools/chargers.py`](../../tools/chargers.py) and
downloaded by the app when the Fuel stations card shows them.

**Data © OpenStreetMap contributors**, available under the
[Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/): see
[openstreetmap.org/copyright](https://www.openstreetmap.org/copyright). These files are a derived database and
stay under the ODbL; the GPL-3.0 of the rest of the repository does not apply to them.

The data is incomplete and may be out of date: few stations have a price, and in Italy most don't say the connector.
The date of the OpenStreetMap data is in the first line of each file, the format in the header of the script. To correct
a station, edit it on [openstreetmap.org](https://www.openstreetmap.org/): it arrives here at the next update.

Phones never query Overpass: the script asks once per country, and a GitHub workflow runs it once a month.
