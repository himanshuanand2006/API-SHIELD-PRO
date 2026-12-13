$ErrorActionPreference = "Stop"
$root  = Split-Path -Parent $PSScriptRoot
$src   = "$root\local-runtime\src"
$test  = "$root\local-runtime\test"
$out   = "$root\local-runtime\out"
$javac = (Get-Command javac -ErrorAction SilentlyContinue).Source
if (-not $javac) { $javac = "C:\Program Files\Java\jdk-27\bin\javac.exe" }
$java = (Get-Command java -ErrorAction SilentlyContinue).Source
if (-not $java) { $java = "C:\Program Files\Java\jdk-27\bin\java.exe" }

New-Item -ItemType Directory -Force -Path $out | Out-Null
$sources = @((Get-ChildItem $src -Recurse -Filter *.java).FullName) + @((Get-ChildItem $test -Recurse -Filter *.java).FullName)
& $javac -J-XX:-UsePerfData -encoding UTF-8 -d $out $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& $java -XX:-UsePerfData -cp $out com.apishield.local.LocalTestSuite
