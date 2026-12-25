"""Saves the versions that Spring Boot releases manage, so the tool can work offline.

Uses real Maven to flatten Spring's official list, including the lists it imports.
Only Spring's published files are read, never a submitted project.

Usage, from the java folder: python3 scripts/save_boot_versions.py 3.5.0 4.2.1

Each line of a saved file holds five tab-separated values: group, version, "own" if Spring
Boot sets the version itself or "imported" if it comes from another list, the property that
sets it (may be empty), and the artifacts, as name or name:type:classifier.
"""

import argparse
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

JAVA = Path(__file__).resolve().parent.parent
OUTPUT = JAVA / "src/main/resources/boot-versions"
HELP_PLUGIN = "org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom"
BOOT = "org.springframework.boot:spring-boot-dependencies"
NS = "{http://maven.apache.org/POM/4.0.0}"


def pom(artifact: str, body: str) -> str:
    return (
        "<project><modelVersion>4.0.0</modelVersion>"
        f"<groupId>x</groupId><artifactId>{artifact}</artifactId><version>1</version>"
        f"<packaging>pom</packaging>{body}</project>"
    )


def flatten(versions: list[str], repo: Path, work: Path) -> ET.Element:
    """Runs Maven once on a throwaway project with one module per release."""
    modules = "".join(f"<module>{v}</module>" for v in versions)
    (work / "pom.xml").write_text(pom("all", f"<modules>{modules}</modules>"))
    group, artifact = BOOT.split(":")
    for v in versions:
        (work / v).mkdir()
        parent = (
            f"<parent><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
            f"<version>{v}</version><relativePath/></parent>"
        )
        (work / v / "pom.xml").write_text(pom(f"boot-{v}", parent))
    result = work / "effective.xml"
    subprocess.run(
        [JAVA / "mvnw", "-B", "-q", "-f", work / "pom.xml", f"-Dmaven.repo.local={repo}",
         HELP_PLUGIN, "-Dverbose=true", f"-Doutput={result}"],
        check=True,
    )
    parser = ET.XMLParser(target=ET.TreeBuilder(insert_comments=True))
    return ET.parse(result, parser).getroot()


def properties_by_source(version: str, repo: Path) -> dict[str, str]:
    """Maps each managed artifact or imported list to the property that sets its version."""
    file = repo / BOOT.replace(".", "/").replace(":", "/") / version / f"spring-boot-dependencies-{version}.pom"
    found = {}
    for d in ET.parse(file).getroot().iterfind(f"{NS}dependencyManagement/{NS}dependencies/{NS}dependency"):
        match = re.fullmatch(r"\$\{(.+)}", d.findtext(f"{NS}version", ""))
        if match:
            found[f"{d.findtext(f'{NS}groupId')}:{d.findtext(f'{NS}artifactId')}"] = match[1]
    return found


def save(version: str, project: ET.Element, repo: Path) -> None:
    properties = properties_by_source(version, repo)
    lines = defaultdict(list)
    for d in project.iterfind(f"{NS}dependencyManagement/{NS}dependencies/{NS}dependency"):
        group, artifact, managed = (d.findtext(NS + t) for t in ("groupId", "artifactId", "version"))
        nodes = list(d)
        # Verbose output puts a comment such as "group:list:1.0, line 5" after each value.
        comment = nodes[nodes.index(d.find(f"{NS}version")) + 1].text
        source = ":".join(comment.strip().split(",")[0].split(":")[:2])
        origin = "own" if source == BOOT else "imported"
        prop = properties.get(f"{group}:{artifact}" if source == BOOT else source, "")
        kind, classifier = d.findtext(f"{NS}type", "jar"), d.findtext(f"{NS}classifier", "")
        plain = kind == "jar" and not classifier
        lines[group, managed, origin, prop].append(artifact if plain else f"{artifact}:{kind}:{classifier}")
    if not lines:
        raise SystemExit(f"No managed versions found for {version}")
    text = "".join("\t".join([*key, " ".join(sorted(names))]) + "\n" for key, names in sorted(lines.items()))
    (OUTPUT / f"{version}.tsv").write_text(text)


def main() -> None:
    args = argparse.ArgumentParser(description="Save the versions managed by Spring Boot releases.")
    args.add_argument("versions", nargs="+")
    args.add_argument("--repo", type=Path, default=Path.home() / ".m2/repository", help="local Maven repository")
    options = args.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        root = flatten(options.versions, options.repo.resolve(), Path(work))
        for project in root.iter(f"{NS}project"):
            name = project.findtext(f"{NS}artifactId", "")
            if name.startswith("boot-"):
                save(name.removeprefix("boot-"), project, options.repo.resolve())


if __name__ == "__main__":
    main()
