@echo off
rem Windows launcher so the tool runs from any directory without remembering the
rem --config flag. It pins bb to this project's bb.edn (which puts src/ on the
rem classpath) and to the entry-point script, both resolved relative to where
rem THIS .cmd file lives (%~dp0) rather than the caller's current directory.
rem
rem Put this file's directory on PATH and invoke from anywhere:
rem   transcript-to-md <export.zip|conversations.json|session.jsonl> [out-dir]
bb --config "%~dp0bb.edn" "%~dp0src\transcript_to_md.clj" %*
