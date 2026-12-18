#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
command -v javac >/dev/null || { echo "JDK 21 not found. Install it (https://adoptium.net) and rerun."; exit 1; }
if command -v mvn >/dev/null; then MVN=mvn; else
  if [ ! -x .maven/apache-maven-3.9.9/bin/mvn ]; then
    echo "Downloading Maven..."
    mkdir -p .maven
    curl -L -o .maven/maven.zip https://archive.apache.org/dist/maven/maven-3/3.9.9/binaries/apache-maven-3.9.9-bin.zip
    unzip -q .maven/maven.zip -d .maven
  fi
  MVN=.maven/apache-maven-3.9.9/bin/mvn
fi
$MVN -q clean package
echo "DONE! Put target/Dismantle.jar into your server's plugins folder."
