#!/usr/bin/env bash
# Publica apenas depois que todos os checks, imagens e pulls anônimos passaram.
set -euo pipefail
: "${GITHUB_REPOSITORY:?Repositório ausente}"
: "${GITHUB_SHA:?Commit ausente}"
: "${GITHUB_REF:?Branch ausente}"
tag="deploy-$GITHUB_SHA"
case "$GITHUB_REF" in
  refs/heads/master) prerelease=false; latest=true ;;
  refs/heads/feat/aws-cicd) prerelease=true; latest=false ;;
  *) printf '%s\n' 'Branch sem autorização de publicação.' >&2; exit 1 ;;
esac

# Um rerun não modifica releases já entregues. Rascunhos interrompidos são completados.
if existing=$(gh release view "$tag" --repo "$GITHUB_REPOSITORY" --json isDraft,isPrerelease --jq '[.isDraft,.isPrerelease] | @tsv' 2>/dev/null); then
  read -r is_draft was_preview <<< "$existing"
  if [[ "$is_draft" == false ]]; then
    if [[ "$GITHUB_REF" == refs/heads/master && "$was_preview" == true ]]; then
      gh release edit "$tag" --repo "$GITHUB_REPOSITORY" --prerelease=false --latest=true
      printf '%s\n' 'Prévia do mesmo commit promovida; assets preservados.'
      exit 0
    fi
    printf '%s\n' 'Release deste commit já publicada; preservada.'
    exit 0
  fi
else
  gh release create "$tag" --repo "$GITHUB_REPOSITORY" --target "$GITHUB_SHA" --draft \
    --title "DistriSchool $GITHUB_SHA" \
    --notes "Imagens e manifests aprovados pelo CI. Commit: $GITHUB_SHA. A prévia da branch não atualiza automaticamente a AWS."
fi

gh release upload "$tag" release/release.json release/deploy.tar.gz --repo "$GITHUB_REPOSITORY" --clobber
gh release edit "$tag" --repo "$GITHUB_REPOSITORY" --draft=false --prerelease="$prerelease" --latest="$latest"
