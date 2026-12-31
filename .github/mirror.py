"""Mirror a published CUG build, never rebuild or overwrite APKs."""
import hashlib
import os
import re
import subprocess

import requests

repo = "Sconance/CUG-Schedule"
tag = os.environ["TAG"]
if not re.fullmatch(r"v\d+\.\d+\.\d+(-beta\.\d+)?", tag):
    raise ValueError("Invalid tag")
token = os.environ.pop("GITEE_TOKEN")
if not token:
    raise ValueError("Missing GITEE_TOKEN")
api = f"https://gitee.com/api/v5/repos/{repo}/releases"


def checked(response):
    response.raise_for_status()
    return response


def git(*args, **kwargs):
    return subprocess.check_output(["git", *args], text=True, **kwargs).strip()


def verify(url):
    data = checked(requests.get(url, timeout=60)).content
    if len(data) != asset["size"] or "sha256:" + hashlib.sha256(data).hexdigest() != asset["digest"]:
        raise ValueError("APK size or SHA-256 mismatch")
    return data


release = checked(requests.get(
    f"https://api.github.com/repos/{repo}/releases/tags/{tag}",
    headers={"Authorization": "Bearer " + os.environ.pop("GH_TOKEN")}, timeout=30
)).json()
if release["draft"]:
    raise ValueError("Draft release")
name = f"CUG-Schedule-{tag}.apk"
asset, = [a for a in release["assets"] if a["name"] == name and a["state"] == "uploaded"]
apk = verify(asset["browser_download_url"])
ref = "refs/tags/" + tag
commit = git("rev-parse", "--verify", ref + "^{commit}")
git("merge-base", "--is-ancestor", commit, "HEAD")
print("Syncing main and", tag, flush=True)
for attempt in range(3):
    remote = git("ls-remote", f"https://gitee.com/{repo}.git", "refs/heads/main", ref, timeout=45)
    refs = {key: sha for sha, key in (line.split() for line in remote.splitlines())}
    if refs.get("refs/heads/main") == git("rev-parse", "HEAD") and refs.get(ref) == git("rev-parse", ref):
        break
    try:
        git("-c", "http.postBuffer=10485760", "-c", "http.version=HTTP/1.1", "-c", "http.lowSpeedLimit=1",
            "-c", "http.lowSpeedTime=40", "-c", "credential.helper=", "-c",
            'credential.helper=!f() { echo username=Sconance; echo "password=$GITEE_TOKEN"; }; f',
            "push", f"https://gitee.com/{repo}.git", "HEAD:refs/heads/main", ref,
            timeout=100, env=dict(os.environ, GITEE_TOKEN=token, GIT_TERMINAL_PROMPT="0"))
        break
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
        if attempt == 2:
            raise
        print("Retrying push", flush=True)

info = dict(name=release["name"] or tag, body=release["body"] or tag,
            prerelease=release["prerelease"], access_token=token)
current = requests.get(f"{api}/tags/{tag}", timeout=30)
if current.status_code == 404 or checked(current).json() is None:
    dest = checked(requests.post(api, json=dict(info, tag_name=tag, target_commitish=commit),
                                 timeout=30)).json()
else:
    dest = checked(current).json()
    if any(dest.get(k) != info[k] for k in ("name", "body", "prerelease")):
        checked(requests.patch(f"{api}/{dest['id']}", json=info, timeout=30))

attachments = f"{api}/{dest['id']}/attach_files"
def attached():
    files = checked(requests.get(attachments, headers={"Authorization": "token " + token},
                                 timeout=30)).json()
    return any(f.get("name") == name for f in files)


for attempt in range(3):
    if attached():
        break
    print("Uploading", name, attempt + 1, flush=True)
    try:
        checked(requests.post(attachments, data={"access_token": token},
                              files={"file": (name, apk, "application/vnd.android.package-archive")},
                              timeout=(60, 120)))
        break
    except (requests.ConnectionError, requests.Timeout):
        if attempt == 2 and not attached():
            raise
url = f"https://gitee.com/{repo}/releases/download/{tag}/{name}"
verify(url)
print("Verified public download:", url, asset["digest"])
