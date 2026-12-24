# Local Docker storage

The owner freed C: and uninstalled/reinstalled Docker on D:, then requested resumption. Current verified installation: Docker Desktop 4.103.0, engine 29.10.2, active data disk D:\Docker\WSL\disk\docker_data.vhdx. C: had approximately 91 GiB free when checked. This replaces the former migration/update blocker.

The fresh engine did not contain the previous project containers/volumes. This resumed work recreated the project services and synthetic databases; it did not delete old disk copies or perform a prune/reset. Older D:\DockerData copies have not been restored or deleted. Do not infer that historical scan IDs still exist in the new database.

The pinned local embedding runtime and weights are downloaded into Docker storage on D:. No source is sent to the temporary model-download container. Its serving container has an internal-only network and a project-owned named model volume. See scripts/setup-embeddings.ps1 and compose.yaml.
