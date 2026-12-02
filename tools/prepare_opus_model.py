"""Prepare the verified English-to-Russian OPUS-MT ZIP for Read2Translate."""

import argparse
import hashlib
from importlib.metadata import version
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from urllib.request import urlretrieve
import zipfile


URL = "https://object.pouta.csc.fi/OPUS-MT-models/en-ru/opus-2020-02-11.zip"
ARCHIVE_SHA256 = "798027c7e4ae7ddf89fea13ce80de517b6726d7e710fa5a9b5a376316dbf1677"
MODEL_SHA256 = "a2a719b92a1d7664497bcc655534cfb7345dfa44e91774fb831f3eeaf07a1d3d"
CONVERTER_VERSION = "4.9.1"
NOTICE = 'OPUS-MT English to Russian, Helsinki-NLP.\nOriginal release: https://github.com/Helsinki-NLP/OPUS-MT-train/blob/master/models/en-ru/README.md\nSource weights: https://object.pouta.csc.fi/OPUS-MT-models/en-ru/opus-2020-02-11.zip\nConverted to CTranslate2 4.9.1 and quantized to INT8 for Read2Translate.\nLicense: CC BY 4.0 (see LICENSE and https://creativecommons.org/licenses/by/4.0/).\n'
MODEL_FILES = ("model.bin", "config.json", "shared_vocabulary.json", "source.spm", "target.spm", "LICENSE")


def sha256(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def prepare(archive, output):
    if version("ctranslate2") != CONVERTER_VERSION:
        raise SystemExit(f"Install ctranslate2=={CONVERTER_VERSION} in this Python environment.")

    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        if archive is None:
            archive = work / "upstream.zip"
            urlretrieve(URL, archive)
        if sha256(archive) != ARCHIVE_SHA256:
            raise SystemExit("The upstream archive did not match the pinned SHA-256.")
        source = work / "source"
        model = work / "model"
        with zipfile.ZipFile(archive) as upstream:
            upstream.extractall(source)
        subprocess.run(
            [
                sys.executable, "-c", "from ctranslate2.converters.opus_mt import main; main()",
                "--model_dir", str(source), "--output_dir", str(model), "--quantization", "int8",
            ],
            check=True,
        )
        if sha256(model / "model.bin") != MODEL_SHA256:
            raise SystemExit("The converted weights did not match the pinned SHA-256.")
        for name in ("source.spm", "target.spm", "LICENSE"):
            shutil.copyfile(source / name, model / name)

        output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_STORED) as package:
            # Use a fixed timestamp and entry order for a reproducible ZIP.
            for name in MODEL_FILES:
                with (model / name).open("rb") as file, package.open(zipfile.ZipInfo(name), "w") as entry:
                    shutil.copyfileobj(file, entry)
            package.writestr(zipfile.ZipInfo("NOTICE.txt"), NOTICE)
    print(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, help="Local copy of the original Helsinki-NLP ZIP")
    parser.add_argument("output", type=Path, help="Path for the Read2Translate model ZIP")
    args = parser.parse_args()
    prepare(args.archive, args.output)
