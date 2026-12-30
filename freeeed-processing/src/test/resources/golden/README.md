# Golden output test

`GoldenOutputTest` processes the small corpus in `corpus/` from start to finish, in both staging
modes, and compares what comes out with the copy recorded in `expected/`. It fails when the
output changes, whatever the reason.

It is a regression test. The recorded output is what the engine produces today, including
results that look wrong (a Word file whose preview fails, an HTML fragment handled as it is).
The test does not say the output is right. It says the output has not changed.

## Running it

    mvn -pl freeeed-processing test -Dtest=GoldenOutputTest

It also runs with the rest of the suite. The two modes together take about four minutes.

The test needs:

- **A Tika server on port 9998.** If none is running, the test starts one and stops it
  afterwards. It looks for `tika-server.jar` where `-Dgolden.tika.jar=...` says, then in a
  complete pack next to the repository (`../freeeed_complete_pack/freeeed-tika/`), then in an
  installed copy (`~/.local/share/FreeEed/freeeed-tika/`).
- **LibreOffice, tesseract, readpst and perl** installed.
- Linux or macOS.

On a machine that lacks any of these the test is **skipped**, with a message that says what is
missing. It does not fail.

Each run leaves its working files in `freeeed-processing/target/golden/<mode>/`: the engine log
(`engine.log`), the raw output (`home/`), and the compared files (`actual/`).

## What is compared

Each file under `expected/<mode>/` is one view of the output. Every view is compared exactly.

| File | What it holds |
|---|---|
| `load-file.csv` | The load file, as written. |
| `zip-listing.txt` | Every entry of the output zip, in the order written, with its size in bytes. |
| `extracted-text.txt` | The extracted text of every document, in full. |
| `previews.txt` | Every HTML preview, in full. |
| `index-requests.txt` | Every request the engine sent to the search index and to the review application. |
| `ENVIRONMENT.txt` | The versions of Tika, LibreOffice, tesseract and readpst at recording. Not compared; printed when the test fails. |

The run needs neither Solr nor the review application. The launcher starts a small HTTP
server in their place, which answers every request and writes it down.

### What is not compared exactly, and why

Three things, each handled in one named place in the test and nowhere else.

1. **The run directory and Java's random temporary names.** The engine records absolute paths
   in a few fields: the source path of a message taken from an mbox file, the text of a preview
   error, the full path sent to the index. The run directory becomes `<RUN>`, and the random
   numbers in temporary file and directory names become `<N>`. Nothing else in those fields is
   touched. See `normalise` in the test.
2. **The size of a PDF image** (`images/` entries in the zip). The renderer writes the time of
   rendering into the PDF, and the length changes with the LibreOffice version and the fonts
   installed. The test checks that each image is present, in its place in the order, and is
   a PDF. The listing shows `PDF` where the size would be.
3. **readpst is made repeatable.** As the engine starts it, readpst is not, in two ways. It
   runs several jobs at once, and the same mailbox then comes out as a different set of files
   on each run. And it writes a random number into the MIME boundary of every message, so the
   bytes, the size and the hash of a message differ from run to run. No recorded output can
   match either. The test points the engine at a wrapper that adds `-j 0` (one job) and
   replaces the random number with a fixed one. The engine itself is unchanged, so the product
   still runs readpst as before. This needs `perl`.

Extracted text is compared exactly, and it depends on the tools: a different Tika or tesseract
version can change it. When the test fails, the message shows the tool versions at recording
next to the versions now. Check those first.

## When the test fails

A failure means the output changed. Find out why before doing anything else:

    diff -r freeeed-processing/src/test/resources/golden/expected/staged \
            freeeed-processing/target/golden/staged/actual

- If the change was **not intended**, the code change is wrong. Fix the code.
- If the change **was intended** (a bug fix that alters output, a new column), record the new
  output and commit it together with the code change, and say in the commit message what
  changed in the output and why:

      mvn -pl freeeed-processing test -Dtest=GoldenOutputTest -Dgolden.update=true

Do not re-record to make a refactoring pass. A refactoring that changes the output is not a
refactoring.

Document ids matter most. Load files that customers already hold refer to documents by id, and
the family links and duplicate masters are ids too. A change that renumbers documents shows up
on every line of `load-file.csv`.

## The corpus

889 documents from 15 files, 14 MB. One file per route through the engine. Among the documents are
106 attachments linked to a parent message and 45 duplicates.

| File | Route it covers | Where it comes from |
|---|---|---|
| `loose/meeting-minutes.txt` | Plain text | Written for this test |
| `loose/parking-notice.txt`, `loose/parking-notice-copy.txt` | A pair of exact duplicates | Written for this test |
| `loose/newsletter.html` | HTML document | Written for this test |
| `loose/fragment.html` | HTML fragment that starts with a comment | Written for this test |
| `office/04-personnel-record.docx`, `office/05-legacy-memo.doc`, `office/07-roster.xlsx` | Office documents: imaging through LibreOffice | Copied from `test-data/11-foia-corpus/`, which `scripts/make_foia_test_corpus.py` generates |
| `pdf/01-response-letter.pdf` | PDF with a text layer | Same |
| `pdf/03-scanned-notice.pdf` | Scanned PDF, no text layer: OCR | Same |
| `image/scanned-note.png` | Image: OCR | Drawn for this test |
| `email/with-attachment.eml` | A loose e-mail with two attachments | Written for this test; the PDF attached is `01-response-letter.pdf` |
| `archive/bundle.zip` | A zip found inside the input | Made for this test from two one-line text files |
| `mailbox/three-messages.mbox` | An mbox file | Written for this test |
| `mailbox/enron-pereira.pst` | A PST with attachments: 873 messages and attachments | A copy of `test-data/pst/zl_pereira-s_000.pst`, from the EDRM Enron Email Data Set |

Every file except the PST is synthetic: the people, addresses and numbers in them are invented.

The PST is real e-mail from the Enron investigation, released to the public by the Federal
Energy Regulatory Commission. The EDRM Enron Email Data Set was produced in EML, PST and NSF
format by ZL Technologies, Inc. and is licensed under a
[Creative Commons Attribution 3.0 United States License](http://creativecommons.org/licenses/by/3.0/us/).
Attribution: ZL Technologies, Inc. (http://www.zlti.com). It is used here because family
links are the output most easily broken, and no tool at hand writes a small PST with
attachments to use in its place.

Changing the corpus changes the expected output. Do both in one commit.
