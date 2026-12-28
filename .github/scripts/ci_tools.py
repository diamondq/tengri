"""Small steps for the GitHub Actions workflows (EO-D22, JH-D23).

Commands:
  settings <path>        write a Maven settings.xml from NEXUS_USERNAME and NEXUS_PASSWORD (JH-D23 point 2)
  check-version <X.Y.Z>  exit 1 unless the argument is a plain release version (JH-D23 point 3)
  next-snapshot <X.Y.Z>  print the next -SNAPSHOT version (X.Y.Z+1-SNAPSHOT)
  set-revision <X.Y.V>   replace the <revision> property in pom.xml (the root POM, EO-D22 point 1)
"""
import os
import re
import sys
from xml.sax.saxutils import escape

VERSION_RE = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")
REVISION_RE = re.compile(r"(<revision>)[^<]*(</revision>)")

SETTINGS = """<?xml version="1.0" encoding="UTF-8"?>
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <servers>
    <server>
      <id>dq-release</id>
      <username>{user}</username>
      <password>{password}</password>
    </server>
  </servers>
  <profiles>
    <profile>
      <id>diamondq-public</id>
      <repositories>
        <repository>
          <id>dq-release</id>
          <url>https://nexus.diamondq.com/repository/maven-public-releases/</url>
          <releases><enabled>true</enabled></releases>
          <snapshots><enabled>false</enabled></snapshots>
        </repository>
      </repositories>
      <pluginRepositories>
        <pluginRepository>
          <id>dq-release</id>
          <url>https://nexus.diamondq.com/repository/maven-public-releases/</url>
          <releases><enabled>true</enabled></releases>
          <snapshots><enabled>false</enabled></snapshots>
        </pluginRepository>
      </pluginRepositories>
    </profile>
  </profiles>
  <activeProfiles>
    <activeProfile>diamondq-public</activeProfile>
  </activeProfiles>
</settings>
"""


def check_version(version):
    if not VERSION_RE.match(version):
        raise ValueError("not a release version X.Y.Z: " + version)
    return version


def next_snapshot(version):
    major, minor, patch = (int(p) for p in VERSION_RE.match(check_version(version)).groups())
    return "%d.%d.%d-SNAPSHOT" % (major, minor, patch + 1)


def set_revision(pom_text, version):
    if len(REVISION_RE.findall(pom_text)) != 1:
        raise ValueError("expected exactly one <revision> property")
    return REVISION_RE.sub(lambda m: m.group(1) + version + m.group(2), pom_text)


def settings_xml(user, password):
    return SETTINGS.format(user=escape(user), password=escape(password))


def main(argv):
    cmd = argv[1]
    if cmd == "settings":
        text = settings_xml(os.environ.get("NEXUS_USERNAME", ""), os.environ.get("NEXUS_PASSWORD", ""))
        with open(argv[2], "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
    elif cmd == "check-version":
        check_version(argv[2])
    elif cmd == "next-snapshot":
        print(next_snapshot(argv[2]))
    elif cmd == "set-revision":
        with open("pom.xml", encoding="utf-8", newline="") as f:
            text = f.read()
        with open("pom.xml", "w", encoding="utf-8", newline="") as f:
            f.write(set_revision(text, argv[2]))
    else:
        raise ValueError("unknown command " + cmd)


if __name__ == "__main__":
    try:
        main(sys.argv)
    except (ValueError, IndexError) as e:
        print("error: " + str(e), file=sys.stderr)
        sys.exit(1)
