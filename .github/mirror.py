"""Publish the existing signed APK, or audit both public endpoints without credentials."""
import hashlib
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

import requests

REPO = "Sconance/CUG-Schedule"
GH = f"https://api.github.com/repos/{REPO}"
GE = f"https://gitee.com/api/v5/repos/{REPO}/releases"
REMOTE = f"https://gitee.com/{REPO}.git"
PATTERN = r"v(\d+)\.(\d+)\.(\d+)(?:-beta\.(\d+))?"
secret = os.environ.pop("GITEE_TOKEN", "")
github = os.environ.pop("GH_TOKEN", "")
headers = {"Authorization": "Bearer " + github} if github else {}
manifest = Path("config/update.json")


class Pending(Exception):
    pass


def retry(operation):
    for attempt, delay in enumerate((15, 30, 60, 120, 0), 1):
        try:
            return operation()
        except (Pending, requests.RequestException, subprocess.SubprocessError) as error:
            if isinstance(error, requests.HTTPError) and error.response.status_code in (401, 403, 422):
                raise
            if not delay:
                raise
            print(f"{operation.__name__}: {type(error).__name__}, attempt {attempt}, waiting {delay}s", flush=True)
            time.sleep(delay)


def http(method, url, **kwargs):
    response = requests.request(method, url, timeout=kwargs.pop("timeout", (20, 60)), **kwargs)
    response.raise_for_status()
    return response


def git(*args, **kwargs):
    return subprocess.check_output(["git", *args], text=True, encoding="utf8", **kwargs).strip()


def push(*refs):
    if not secret:
        raise ValueError("Missing GITEE_TOKEN")
    git("-c", "http.postBuffer=10485760", "-c", "http.version=HTTP/1.1",
        "-c", "http.lowSpeedLimit=1", "-c", "http.lowSpeedTime=60", "-c", "credential.helper=",
        "-c", 'credential.helper=!f() { echo username=Sconance; echo "password=$GITEE_TOKEN"; }; f',
        "push", REMOTE, *refs, timeout=150,
        env=dict(os.environ, GITEE_TOKEN=secret, GIT_TERMINAL_PROMPT="0"))


def remote_refs():
    lines = git("ls-remote", REMOTE, "refs/heads/main", "refs/tags/*", timeout=45)
    return {ref: sha for sha, ref in (line.split() for line in lines.splitlines())}


def source(check=False):
    refs = remote_refs()
    expected = {"refs/heads/main": git("rev-parse", "HEAD")}
    for tag in git("tag").splitlines():
        if re.fullmatch(PATTERN, tag):
            ref = "refs/tags/" + tag
            expected[ref] = git("rev-parse", ref)
    missing = [key for key, sha in expected.items() if refs.get(key) != sha]
    if missing and check:
        raise Pending("Mirror behind: " + ", ".join(missing))
    if missing:
        push(*["HEAD:refs/heads/main" if key == "refs/heads/main" else key for key in missing])
    print("Source", expected["refs/heads/main"], "tags", len(expected) - 1)


def version(tag):
    match = re.fullmatch(PATTERN, tag)
    if not match:
        raise ValueError("Invalid release tag")
    a, b, c, beta = match.groups()
    return int(a), int(b), int(c), beta is None, int(beta or 0)


def notes(body):
    return (body or "").replace("\r\n", "\n").strip()


def load(tag):
    version(tag)
    rel = http("GET", f"{GH}/releases/tags/{tag}", headers=headers).json()
    if rel["draft"] or rel["prerelease"] != ("-beta." in tag):
        raise ValueError("Unexpected release channel")
    name = f"CUG-Schedule-{tag}.apk"
    assets = [a for a in rel["assets"] if a["name"] == name and a["state"] == "uploaded"]
    if len(assets) != 1 or not assets[0].get("digest"):
        raise Pending("Expected one signed GitHub APK with digest")
    asset = assets[0]
    gradle = git("show", f"refs/tags/{tag}:app/build.gradle.kts")
    code = int(re.search(r"versionCode\s*=\s*(\d+)", gradle)[1])
    if re.search(r'versionName\s*=\s*"([^"]+)"', gradle)[1] != tag[1:]:
        raise ValueError("Version and tag disagree")
    return dict(versionName=tag[1:], versionCode=code, channel="beta" if rel["prerelease"] else "stable",
                title=rel["name"] or tag, changelog=notes(rel["body"]),
                apk=dict(name=name, size=asset["size"], sha256=asset["digest"].removeprefix("sha256:"),
                         github=asset["browser_download_url"],
                         gitee=f"https://gitee.com/{REPO}/releases/download/{tag}/{name}"))


def download(apk, site):
    data = http("GET", apk[site], timeout=(30, 120)).content
    if len(data) != apk["size"] or hashlib.sha256(data).hexdigest() != apk["sha256"]:
        raise ValueError(f"{site}: file mismatch, refusing to overwrite")
    print(site, apk["name"], len(data), apk["sha256"], flush=True)
    return data


def lookup(tag):
    r = requests.get(f"{GE}/tags/{tag}", timeout=30)
    if r.status_code == 404:
        return None
    r.raise_for_status()
    return r.json()


def matches(rel, info):
    return (rel["name"] == info["name"] and notes(rel["body"]) == info["body"]
            and rel["prerelease"] == info["prerelease"])


def publish(tag, data):
    apk = data["apk"]
    binary = retry(lambda: download(apk, "github"))
    ref = "refs/tags/" + tag
    commit = git("rev-parse", ref + "^{commit}")
    git("merge-base", "--is-ancestor", commit, "HEAD")
    if not secret:
        raise ValueError("Missing GITEE_TOKEN")

    def setup():
        if remote_refs().get(ref) != git("rev-parse", ref):
            push(ref)
        info = dict(name=data["title"], body=data["changelog"],
                    prerelease=data["channel"] == "beta", access_token=secret)
        rel = lookup(tag)
        if not rel:
            rel = http("POST", GE, json=dict(info, tag_name=tag, target_commitish=commit)).json()
        elif not matches(rel, info):
            http("PATCH", f"{GE}/{rel['id']}", json=info)
        return f"{GE}/{rel['id']}/attach_files"

    endpoint = retry(setup)

    def upload():
        rel = lookup(tag)
        if not rel:
            raise Pending("Release not yet visible")
        files = http("GET", endpoint, headers={"Authorization": "token " + secret}).json()
        for items in (rel["assets"], files):
            if sum(item.get("name") == apk["name"] for item in items) > 1:
                raise ValueError("Duplicate remote attachments, manual review required")
        # The previous POST may have reached Gitee despite a client timeout.
        try:
            download(apk, "gitee")
            return
        except requests.HTTPError as e:
            if e.response.status_code != 404:
                raise
        if any(item.get("name") == apk["name"] for item in files + rel["assets"]):
            raise Pending("Waiting for public download")
        print("Uploading", apk["name"], flush=True)
        http("POST", endpoint, data={"access_token": secret},
             files={"file": (apk["name"], binary, "application/vnd.android.package-archive")},
             timeout=(90, 150))

    retry(upload)
    retry(lambda: download(apk, "gitee"))


def verify(tag, data):
    source(check=True)
    rel = lookup(tag)
    if not rel or not matches(rel, dict(name=data["title"], body=data["changelog"],
                                       prerelease=data["channel"] == "beta")):
        raise Pending("Release metadata mismatch")
    if sum(a["name"] == data["apk"]["name"] for a in rel["assets"]) != 1:
        raise Pending("Expected exactly one Gitee APK")
    for site in ("github", "gitee"):
        download(data["apk"], site)
    for path in (manifest, Path("config/semester.json")):
        local = json.loads(path.read_bytes())
        for base in (f"https://raw.githubusercontent.com/{REPO}/main", f"https://gitee.com/{REPO}/raw/main"):
            if http("GET", f"{base}/{path.as_posix()}").json() != local:
                raise Pending(f"Stale {path} at {base}")
    latest = json.loads(manifest.read_bytes())
    if version(tag) >= version("v" + latest["versionName"]) and latest != data:
        raise Pending("Manifest mismatch")
    print("Verified source, tags, release, public APKs and both configuration files")


if __name__ == "__main__":
    mode = sys.argv[1]
    if mode == "source":
        retry(source)
    else:
        tag = os.getenv("TAG") or "v" + json.loads(manifest.read_bytes())["versionName"]
        data = retry(lambda: load(tag))
        if mode == "release":
            publish(tag, data)
        elif mode == "manifest":
            if not manifest.exists() or version(tag) >= version("v" + json.loads(manifest.read_bytes())["versionName"]):
                manifest.write_bytes((json.dumps(data, ensure_ascii=False, indent=2) + "\n").encode())
        elif mode == "audit":
            retry(lambda: verify(tag, data))
        else:
            raise ValueError(mode)
