# HW4 · Plan a day in Minneapolis

Choose activities that fit a budget and a time limit, then see how the forecast changes your choices. You'll compare two ways of picking activities and show the result on a map.

## Open and run

1. Install [VS Code](https://code.visualstudio.com/download) and Microsoft's **Extension Pack for Java** from the Extensions tab.
2. Install a [JDK 21](https://adoptium.net/temurin/releases?version=21), such as Eclipse Temurin. Choose **x64** on Windows or an Intel Mac and **AArch64** on Apple Silicon. On Windows, make sure the [Microsoft Visual C++ Redistributable (x64)](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist/) is installed for the SCIP solver. Restart VS Code after installing the JDK.
3. Unzip the download. In VS Code, choose **File → Open Folder** and open the folder that contains **pom.xml**, **src**, and **data**. Approve the trust prompt for this course folder if it appears. Stay online for the first import so VS Code can download the libraries. Wait for Java to finish loading.
4. Open **src/StarterCheck.java** and click **▶ Run Java**. Look for **Solver check passed: SCIP** and **Starter checks passed** in the Terminal panel. This checks the supplied tools and data. Your own work starts in milestone 1.
5. Open **src/TripView.java** and click **▶ Run Java**. It opens a sample map. Press **C** for the sample chart and **M** to return to the map.

VS Code reads **pom.xml** and fetches Processing Core and OR-Tools with SCIP. There is no separate Maven, Processing app, or SCIP download for this workflow. You can use the saved weather and paths offline once the libraries have downloaded. The live API buttons need internet.

If the imports are red or **Run Java** is missing, check that the Extensions tab shows **Extension Pack for Java** installed and that the top level in Explorer contains **pom.xml**. Give the first import time to finish. If you already had an earlier version of HW4 open, choose **Yes** when VS Code asks to synchronize the Java project. If the CSV and map checks pass but the solver fails to load on Windows, check the JDK and Visual C++ installer architectures.

## Where the data comes from

- **Activities** come from **data/activities-small.csv**. Start with its four rows. Use **data/activities.csv** for larger experiments.
- **Weather** comes from [Open-Meteo](https://open-meteo.com/en/docs). In the map window, press **L** to try the live Minneapolis forecast and **S** to switch back to the saved example. Use the supplied **WeatherClient** to get the forecast and match an hour to its precipitation probability. Use the saved data when checking results so everyone gets the same input.
- **Walking routes** open with saved paths. Click **Refresh route** to try the supplied walking API for the stops on screen. If the request fails, the saved path is still available. For a quick map exercise, enter **D**, **A**, and **B** on separate lines in **data/route.txt**, save, and press **R** in the map window.

## Five milestones

Use ordinary loops, `List`, and `ArrayList` for the assignment. The practice CSV has a fixed column order and simple comma-separated fields. The supplied weather helper returns a list of hourly forecasts, and the map takes a list of stop IDs in visit order.

| Step | Where to work | What to check |
|---|---|---|
| 1. Load activities | **ActivityCatalog.loadActivities()** | Start at row index 1 and split each line at the commas. Check for missing fields, negative costs, nonpositive durations, scores outside 0–10, and sensitivity outside 0–1. Look through the activities already in your list for a repeated ID. Add each valid **Activity** in file order and report the row number for errors. The practice rows total $55 and 240 minutes. |
| 2. Score for weather | **TripPlanner.scoreCatalog()**, **Activity.adjustedScore()** | Divide the forecast percentage by 100. Multiply the base score by **(1 − probability × sensitivity)**. At 80%, A scores 1.8 and C stays at 7. |
| 3. Pick activities with greedy | **TripPlanner.greedy()** | Keep the remaining activity indices in a list. Find the best score with a loop, try that activity, and remove its index from the list. Skip any that would exceed the budget, time, or count limit. In dry weather, with $30, 120 activity minutes and up to 3 stops, expect A and D for 11. |
| 4. Finish the SCIP model | **ScipTemplate**, **TripPlanner.exact()** | Use a 0-or-1 decision for each activity. Fill in the time and score coefficients. With the same inputs, expect B and C for 14. |
| 5. Compare and map | **TripPlanner.writeExperiments()**, **TripView** | Compare both methods at $20, $30, and $40 and at 0%, 40%, and 80% precipitation. Save the results to **results.csv** and plot the scores. Pass the selected IDs in visit order to **TripView.setRoute()**. Use A–D for the map. |

Start at the first TODO. The demo chart uses fixed example scores, so you can preview the window before your planner is ready.

## Optional Twin Cities explorer

In **TripView**, click **Twin Cities** or press **T**. Start with **All stops** and try a saved walk to **Stillwater** or **Lake Minnetonka**. Saved walks work offline. To try your own places, choose **Build a walk**, click two to five stops, and click **Route stops**. Getting the custom walking route needs internet.

After milestones 2 and 3, try **Greedy**. After milestone 4, try **SCIP**. Both buttons use the methods you wrote for HW4. For **Lake Minnetonka**, compare **8h** and **12h**. Then set it to **9h** and switch the rain chance. Which stop would you visit, and how much time is left after walking? Visit times and scores are supplied practice values. The regional explorer is optional and has no additional code to write or checkoff. Click **HW4 planner** to return to the four-activity homework.

Street data comes from [MetroGIS](https://www.arcgis.com/home/item.html?id=614698911771452c8f75e28619c91b75). Walking paths come from [FOSSGIS OSRM](https://routing.openstreetmap.de/about.html#usage-policy) and © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). The saved paths are available under the [ODbL](https://opendatacommons.org/licenses/odbl/1-0/).

The explorer's water shapes come from the [USGS National Hydrography Dataset](https://www.usgs.gov/national-hydrography/national-hydrography-dataset).
