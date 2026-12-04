package br.com.vanep.contractdocument.dto;

import br.com.vanep.media.model.MediaFileModel;

public record ContractPdfDTO(MediaFileModel file, String fileName) {}
