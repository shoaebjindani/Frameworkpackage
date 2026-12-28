package Frameworkpackage;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Blob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.log4j.Logger;

@WebFilter(urlPatterns = "/BufferedImagesFolder/*")
public class BufferedImagesAttachmentFilter implements Filter {
	private static final Logger logger = Logger.getLogger(BufferedImagesAttachmentFilter.class);

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (!(request instanceof HttpServletRequest) || !(response instanceof HttpServletResponse)) {
			chain.doFilter(request, response);
			return;
		}

		HttpServletRequest httpRequest = (HttpServletRequest) request;
		HttpServletResponse httpResponse = (HttpServletResponse) response;
		String pathInfo = httpRequest.getPathInfo();
		String fileName = pathInfo == null || pathInfo.length() < 2 ? null : pathInfo.substring(1);
		Long attachmentId = parseAttachmentId(fileName);

		if (fileName == null || fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0 || attachmentId == null) {
			chain.doFilter(request, response);
			return;
		}

		String realPath = httpRequest.getServletContext().getRealPath("BufferedImagesFolder");
		if (realPath != null && new java.io.File(realPath, fileName).isFile()) {
			chain.doFilter(request, response);
			return;
		}

		try (Connection connection = new CommonFunctions().getConnectionJDBC()) {
			streamAttachment(connection, fileName, attachmentId, httpRequest, httpResponse, chain);
		} catch (ClassNotFoundException | SQLException ex) {
			logger.error("Could not retrieve missing attachment " + fileName, ex);
			if (!httpResponse.isCommitted()) {
				httpResponse.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
			}
		}
	}

	private void streamAttachment(Connection connection, String requestedName, long attachmentId,
			HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws SQLException, IOException, ServletException {
		String sql = "SELECT file_name, attachment_asblob FROM tbl_attachment_mst "
				+ "WHERE attachment_id = ? AND activate_flag = 1";
		try (PreparedStatement statement = connection.prepareStatement(sql)) {
			statement.setLong(1, attachmentId);
			try (ResultSet result = statement.executeQuery()) {
				if (!result.next()) {
					chain.doFilter(request, response);
					return;
				}

				String storedName = result.getString("file_name");
				Blob blob = result.getBlob("attachment_asblob");
				if (storedName == null || !(attachmentId + storedName).equals(requestedName) || blob == null) {
					chain.doFilter(request, response);
					return;
				}

				try {
					String contentType = request.getServletContext().getMimeType(requestedName);
					response.setContentType(contentType == null ? "application/octet-stream" : contentType);
					response.setContentLengthLong(blob.length());
					try (InputStream input = blob.getBinaryStream()) {
						byte[] buffer = new byte[8192];
						int bytesRead;
						while ((bytesRead = input.read(buffer)) != -1) {
							response.getOutputStream().write(buffer, 0, bytesRead);
						}
					}
					response.flushBuffer();
				} finally {
					blob.free();
				}
			}
		}
	}

	private Long parseAttachmentId(String fileName) {
		if (fileName == null) {
			return null;
		}
		int prefixLength = 0;
		while (prefixLength < fileName.length() && Character.isDigit(fileName.charAt(prefixLength))) {
			prefixLength++;
		}
		if (prefixLength == 0) {
			return null;
		}
		try {
			return Long.valueOf(fileName.substring(0, prefixLength));
		} catch (NumberFormatException ex) {
			return null;
		}
	}

}
