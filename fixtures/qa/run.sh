#!/bin/sh
set -eu
java -Xmx128m -jar /app/fixture.jar probe
# A nonzero threshold outcome is retained as data; other tools still collect their evidence.
set +e
/usr/bin/k6 run --no-usage-report --include-system-env-vars=false --no-color --quiet /probe/load.js >/tmp/k6.log 2>&1
k6_status=$?
set -e
printf '%s' "$k6_status" >/tmp/k6-exit.txt
java -Xmx96m -jar /app/jacococli.jar dump --address fixture --port 6300 --destfile /tmp/coverage.exec >/tmp/jacoco.log
java -Xmx96m -jar /app/jacococli.jar report /tmp/coverage.exec --classfiles /app/SeatLedger.class --sourcefiles /app/source --xml /tmp/coverage.xml >>/tmp/jacoco.log
java -Xmx128m -jar /app/fixture.jar report
