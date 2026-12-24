# Resolve the Docker CLI and its credential helper together without changing global PATH.
if(-not (Get-Command docker.exe -CommandType Application -ErrorAction SilentlyContinue)) {
    foreach($directory in @('D:/Docker/Desktop/resources/bin','C:/Program Files/Docker/Docker/resources/bin')) {
        if(Test-Path -LiteralPath "$directory/docker.exe") {$env:PATH="$directory;$env:PATH";break}
    }
}
